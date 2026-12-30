package io.vanillabp.cockpit.camunda8.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.camunda.client.api.command.ClientHttpException;
import io.camunda.client.api.search.request.ProcessInstanceSearchRequest;
import io.camunda.client.api.search.response.ProcessInstance;
import io.vanillabp.camunda8.client.Camunda8ClientFactoryRegistry;
import io.vanillabp.cockpit.camunda8.Camunda8Clients;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitBridge;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitDeployments;
import io.vanillabp.cockpit.camunda8.Camunda8WorkflowStartMoments;
import io.vanillabp.cockpit.extension.BusinessCockpitExtension;
import io.vanillabp.cockpit.extension.config.BusinessCockpitConfiguration;
import io.vanillabp.cockpit.extension.outbox.BusinessCockpitOperations;
import io.vanillabp.cockpit.extension.outbox.BusinessCockpitOutbox;
import io.vanillabp.cockpit.extension.spi.BusinessCockpitEventPublisher;
import io.vanillabp.cockpit.extension.templating.Templating;
import io.vanillabp.cockpit.extension.transport.BusinessCockpitTransport;
import io.vanillabp.integration.extension.spi.election.WorkflowElection;
import io.vanillabp.integration.extension.spi.election.WorkflowStart;
import io.vanillabp.integration.extension.spi.handler.ExtensionHandlers;
import io.vanillabp.integration.extension.spi.resolver.TaskDeliveryLogResolver;
import io.vanillabp.integration.extension.spi.resolver.TransactionRunnerResolver;
import io.vanillabp.integration.spi.IdentifierScoping;
import io.vanillabp.integration.spi.PhaseOperation;
import io.vanillabp.integration.spi.PhaseOperationRegistry;
import io.vanillabp.integration.spi.PhaseTwoCall;
import io.vanillabp.integration.spi.PhaseTwoPermanentFailure;
import io.vanillabp.integration.spi.PhaseTwoRetryLater;
import io.vanillabp.integration.spi.TaskDelivery;
import io.vanillabp.integration.spi.TaskDeliveryLog;
import io.vanillabp.integration.spi.TransactionRunner;
import io.vanillabp.integration.spi.workflowtask.WorkflowTaskClaims;
import io.vanillabp.integration.test.utils.CapturedOutput;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * What happens to a change of a workflow which ended and whose history Camunda 8 already removed.
 * <p>
 * The storage holds no record and never will again. Where the bridge can tell that from a record which
 * is not written yet, the outbox entry ends without a report. Everywhere else it waits for ten minutes
 * and is blocked. The tests run the bridge together with the extension of the Business Cockpit, because
 * only the two together show it.
 */
@ExtendWith(SuppressOutputExtension.class)
public class Camunda8CleanedUpWorkflowTest {

  private static final String ADAPTER_ID = "c8";

  private static final String MODULE_ID = "cockpit-module";

  private static final String PROCESS_ID = "CockpitProcess";

  private static final String AGGREGATE_ID = "4711";

  private static final long WORKFLOW_KEY = 2251799813685331L;

  private static final String WORKFLOW_ID = String.valueOf(WORKFLOW_KEY);

  private static final long USER_TASK_KEY = 2251799813685350L;

  private static final long A_LATER_WORKFLOW = 2251799813685400L;

  private static final long A_WORKFLOW_OF_ANOTHER_PARTITION = 4503599627370501L;

  private static final Duration INSIDE_THE_WINDOW = Duration.ofMinutes(1);

  /** Longer than the ten minutes the extension waits for a record. */
  private static final Duration AFTER_THE_WINDOW = Duration.ofMinutes(11);

  private final Camunda8ClientFactoryRegistry clientFactories = mock(
      Camunda8ClientFactoryRegistry.class, RETURNS_DEEP_STUBS);

  private final WorkflowElection election = mock(WorkflowElection.class);

  private final BusinessCockpitTransport transport = mock(BusinessCockpitTransport.class);

  private final PhaseOperationRegistry operations = new PhaseOperationRegistry();

  /** VanillaBP's delivery log, which holds the row of the start and when it was written. */
  private final TaskDeliveryLog deliveryLog = mock(TaskDeliveryLog.class);

  /** The search for the latest workflows, of which this cluster holds none unless a test says so. */
  private final ProcessInstanceSearchRequest latest = mock(ProcessInstanceSearchRequest.class, RETURNS_DEEP_STUBS);

  @BeforeEach
  public void theStorageHoldsNothingOfTheWorkflowAnyMore() {

    final var client = clientFactories.getFactory(ADAPTER_ID).getClient();
    final var notFound = new ClientHttpException(404, "Not Found");
    when(client.newProcessInstanceGetRequest(anyLong()).send().join()).thenThrow(notFound);
    when(client.newUserTaskGetRequest(anyLong()).send().join()).thenThrow(notFound);
    final var workflows = client.newProcessInstanceSearchRequest();
    when(workflows.filter(any(Consumer.class))).thenReturn(workflows);
    when(workflows.send().join().items()).thenReturn(List.of());
    when(workflows.sort(any(Consumer.class))).thenReturn(latest);
    when(latest.page(any(Consumer.class))).thenReturn(latest);
    when(latest.send().join().items()).thenReturn(List.of());
    final var userTasks = client.newUserTaskSearchRequest();
    when(userTasks.filter(any(Consumer.class))).thenReturn(userTasks);
    when(userTasks.send().join().items()).thenReturn(List.of());

    final var scoping = mock(IdentifierScoping.class);
    when(scoping.scopedProcessId(MODULE_ID, PROCESS_ID, ADAPTER_ID)).thenReturn(PROCESS_ID);
    final var claims = mock(WorkflowTaskClaims.class);
    when(claims.resolveWorkflowAggregateIdName(MODULE_ID, PROCESS_ID)).thenReturn("loanId");
    final var handlers = mock(ExtensionHandlers.class);
    when(handlers.workflowAggregateOf(anyString(), anyString())).thenReturn(Optional.of(Object.class));
    final var deliveryLogs = mock(TaskDeliveryLogResolver.class);
    when(deliveryLogs.resolveFor(Object.class)).thenReturn(deliveryLog);
    when(deliveryLog.workflowStartOf(anyString(), anyString(), anyString())).thenReturn(Optional.empty());
    final var bridge = new Camunda8CockpitBridge(
        new Camunda8Clients(clientFactories, scoping)
            .of(ADAPTER_ID), claims, election, new Camunda8CockpitDeployments(), () -> mock(
                BusinessCockpitEventPublisher.class), new Camunda8WorkflowStartMoments(
                    () -> deliveryLogs, () -> handlers));

    final var transactions = mock(TransactionRunner.class);
    when(transactions.requireTransaction(any()))
        .thenAnswer(call -> call.<Supplier<?>>getArgument(0).get());
    final var transactionRunners = mock(TransactionRunnerResolver.class);
    when(transactionRunners.resolveFor(any())).thenReturn(transactions);
    new BusinessCockpitExtension(
        mock(BusinessCockpitConfiguration.class), transport, List.of(bridge), List
            .of(), handlers, Templating
                .none(), mock(BusinessCockpitOutbox.class), transactionRunners, () -> election)
        .registerOperations(operations);

  }

  @Test
  @DisplayName("A change of a workflow whose history was removed ends its entry, because the storage holds a later workflow")
  public void theExporterIsPastTheWorkflow(
      final CapturedOutput output) {

    theStartIsWrittenDownWithoutItsVersion();
    theStorageHolds(A_LATER_WORKFLOW);

    theChangeOfTheWorkflowIsDropped(INSIDE_THE_WINDOW);

    assertTrue(
        output
            .getAllOfThisTest()
            .contains("Camunda 8 holds no record of workflow '%s', but it holds one which started later".formatted(
                WORKFLOW_ID)),
        output.getAllOfThisTest());

  }

  @Test
  @DisplayName("A workflow of another partition or an earlier one says nothing, so the change waits and is blocked")
  public void anotherPartitionProvesNothing() {

    theStartIsWrittenDownWithoutItsVersion();
    theStorageHolds(A_WORKFLOW_OF_ANOTHER_PARTITION, WORKFLOW_KEY - 1);

    theChangeOfTheWorkflowComesAgain();
    theChangeOfTheWorkflowIsBlocked();

  }

  @Test
  @DisplayName("Where nothing started since, a workflow which started more than a day ago is gone once the wait is over")
  public void aQuietClusterAndAnOldWorkflow(
      final CapturedOutput output) {

    theStartIsWrittenDownWithoutItsVersion();
    theWorkflowStarted(Duration.ofDays(2), WORKFLOW_ID);

    theChangeOfTheWorkflowComesAgain();
    theChangeOfTheWorkflowIsDropped(AFTER_THE_WINDOW);

    assertTrue(output.getAllOfThisTest().contains("more than a day ago"), output.getAllOfThisTest());

  }

  @Test
  @DisplayName("Where nothing started since, a workflow which started within the last day blocks its entry, as the storage may be behind")
  public void aQuietClusterAndAYoungWorkflow() {

    theStartIsWrittenDownWithoutItsVersion();
    theWorkflowStarted(Duration.ofHours(23), WORKFLOW_ID);

    theChangeOfTheWorkflowIsBlocked();

  }

  @Test
  @DisplayName("The row of another workflow of the aggregate, and a row nobody can read, say nothing about the age")
  public void anAgeNobodyKnowsBlocks() {

    theStartIsWrittenDownWithoutItsVersion();
    theWorkflowStarted(Duration.ofDays(2), "2251799813685000");
    theChangeOfTheWorkflowIsBlocked();

    when(deliveryLog.workflowStartOf(anyString(), anyString(), anyString()))
        .thenThrow(new IllegalStateException("the database is down"));
    theChangeOfTheWorkflowIsBlocked();

  }

  @Test
  @DisplayName("A change of an aggregate without a start row is blocked, because it may never have had a workflow")
  public void aWorkflowWithoutAStartRowBlocksItsEntry() {

    when(election.workflowStartOf(MODULE_ID, PROCESS_ID, AGGREGATE_ID)).thenReturn(Optional.empty());
    theStorageHolds(A_LATER_WORKFLOW);

    theChangeOfTheWorkflowIsBlocked();

  }

  @Test
  @DisplayName("A change of a user task of a workflow whose history was removed ends its entry")
  public void aUserTaskOfARemovedWorkflowEndsItsEntry(
      final CapturedOutput output) {

    // the start is known with its version here, and that does not help a user task
    when(election.workflowStartOf(MODULE_ID, PROCESS_ID, AGGREGATE_ID))
        .thenReturn(Optional.of(new WorkflowStart(ADAPTER_ID, WORKFLOW_ID, "1", true)));
    theStorageHolds(A_LATER_WORKFLOW);

    assertDoesNotThrow(() -> dispatchTheChangeOfTheUserTask(INSIDE_THE_WINDOW));

    verifyNoInteractions(transport);
    assertTrue(
        output
            .getAllOfThisTest()
            .contains("Camunda 8 holds no record of user task '%d'".formatted(USER_TASK_KEY)),
        output.getAllOfThisTest());

  }

  /**
   * The storage may keep workflows and user tasks in two indexes, and each becomes visible on its own.
   * So a later workflow says nothing about a task as long as nobody knows the workflow of that task.
   */
  @Test
  @DisplayName("A user task of a workflow nobody knows waits and is blocked, because a later workflow may be visible before the task is")
  public void aUserTaskWithoutItsWorkflowBlocksItsEntry() {

    theStorageHolds(A_LATER_WORKFLOW);

    assertThrows(PhaseTwoRetryLater.class, () -> dispatchTheChangeOfTheUserTask(INSIDE_THE_WINDOW));
    assertThrows(PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOfTheUserTask(AFTER_THE_WINDOW));

  }

  @Test
  @DisplayName("A user task is blocked where the storage still holds its workflow, because then the id is wrong")
  public void aUserTaskOfAWorkflowWhichIsThereBlocksItsEntry() {

    theStartIsWrittenDownWithoutItsVersion();
    theStorageHolds(A_LATER_WORKFLOW);
    final var read = clientFactories
        .getFactory(ADAPTER_ID)
        .getClient()
        .newProcessInstanceGetRequest(WORKFLOW_KEY)
        .send();
    doReturn(mock(ProcessInstance.class)).when(read).join();

    assertThrows(PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOfTheUserTask(AFTER_THE_WINDOW));

  }

  @Test
  @DisplayName("The age of a workflow says nothing about its user task, so on a quiet cluster the change of a task is blocked")
  public void aUserTaskOnAQuietClusterBlocksItsEntry() {

    theStartIsWrittenDownWithoutItsVersion();
    theWorkflowStarted(Duration.ofDays(2), WORKFLOW_ID);

    assertThrows(PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOfTheUserTask(AFTER_THE_WINDOW));

  }

  private void theStartIsWrittenDownWithoutItsVersion() {

    when(election.workflowStartOf(MODULE_ID, PROCESS_ID, AGGREGATE_ID))
        .thenReturn(Optional.of(new WorkflowStart(ADAPTER_ID, WORKFLOW_ID, null, true)));

  }

  private void theWorkflowStarted(
      final Duration ago,
      final String workflowId) {

    when(deliveryLog.workflowStartOf(MODULE_ID, PROCESS_ID, AGGREGATE_ID))
        .thenReturn(
            Optional
                .of(
                    TaskDelivery
                        .workflowStart(
                            ADAPTER_ID, MODULE_ID, PROCESS_ID, AGGREGATE_ID, workflowId, Instant
                                .now()
                                .minus(ago))));

  }

  private void theStorageHolds(
      final long... workflowKeys) {

    final var workflows = Arrays
        .stream(workflowKeys)
        .mapToObj(key -> {
          final var workflow = mock(ProcessInstance.class);
          when(workflow.getProcessInstanceKey()).thenReturn(key);
          return workflow;
        })
        .toList();
    when(latest.send().join().items()).thenReturn(workflows);

  }

  private void theChangeOfTheWorkflowIsDropped(
      final Duration waited) {

    assertDoesNotThrow(() -> dispatchTheChangeOfTheWorkflow(waited));
    verifyNoInteractions(transport);

  }

  private void theChangeOfTheWorkflowComesAgain() {

    assertThrows(PhaseTwoRetryLater.class, () -> dispatchTheChangeOfTheWorkflow(INSIDE_THE_WINDOW));

  }

  private void theChangeOfTheWorkflowIsBlocked() {

    assertThrows(PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOfTheWorkflow(AFTER_THE_WINDOW));
    verifyNoInteractions(transport);

  }

  private void dispatchTheChangeOfTheWorkflow(
      final Duration waited) {

    dispatch(BusinessCockpitOperations.publishWorkflowEvent(), Map.of(), waited);

  }

  private void dispatchTheChangeOfTheUserTask(
      final Duration waited) {

    dispatch(
        BusinessCockpitOperations.publishUserTaskEvent(),
        Map.of(BusinessCockpitOperations.ARG_USER_TASK_ID, String.valueOf(USER_TASK_KEY)), waited);

  }

  /**
   * Dispatches an entry for a change which happened that long ago. The outbox does not count an entry
   * as attempted if it came back because the BPMS had not written the workflow.
   */
  private void dispatch(
      final PhaseOperation operation,
      final Map<String, String> whatItNames,
      final Duration waited) {

    final var args = new LinkedHashMap<>(whatItNames);
    args.put(BusinessCockpitOperations.ARG_EVENT_KIND, "UPDATED");
    args.put(BusinessCockpitOperations.ARG_EVENT_ID, "event-1");
    args.put(BusinessCockpitOperations.ARG_TIMESTAMP, OffsetDateTime.now().minus(waited).toString());
    args.put(BusinessCockpitOperations.ARG_RESOLVED_WHEN_DISPATCHED, "true");
    final var entry = PhaseTwoCall.of(operation, MODULE_ID, PROCESS_ID, AGGREGATE_ID, ADAPTER_ID, args);
    operations.dispatchFor(operation.name()).orElseThrow().dispatch(entry, false);

  }

}
