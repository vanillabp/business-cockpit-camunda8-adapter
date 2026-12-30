package io.vanillabp.cockpit.camunda8.springboot.test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.camunda.client.CamundaClient;
import io.camunda.client.api.search.enums.UserTaskState;
import io.vanillabp.camunda8.client.Camunda8ClientFactoryRegistry;
import io.vanillabp.camunda8.client.Camunda8Errors;
import io.vanillabp.camunda8.test.ClusterUnderTest;
import io.vanillabp.cockpit.extension.BusinessCockpitExtension;
import io.vanillabp.cockpit.extension.outbox.BusinessCockpitOperations;
import io.vanillabp.cockpit.extension.test.support.CockpitServer;
import io.vanillabp.integration.extension.spi.election.WorkflowElection;
import io.vanillabp.integration.extension.spi.election.WorkflowStart;
import io.vanillabp.integration.spi.PhaseOperation;
import io.vanillabp.integration.spi.PhaseOperationRegistry;
import io.vanillabp.integration.spi.PhaseTwoCall;
import io.vanillabp.integration.spi.PhaseTwoPermanentFailure;
import io.vanillabp.integration.spi.PhaseTwoRetryLater;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * A cluster which removes the history of an ended workflow after twenty seconds, and an application
 * which changes the workflow's aggregate after that.
 * <p>
 * The cluster belongs to this class, and only one workflow runs on it at first. So it is quiet: the
 * storage holds nothing which is newer than the removed workflow. How long an entry has waited and how
 * long ago the workflow started are written with an older moment, because nobody waits for a day.
 */
@ExtendWith(SuppressOutputExtension.class)
@SuppressOutputExtension.SuppressBackgroundOutput
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = TestApplication.class)
@DirtiesContext
public class Camunda8RemovedHistoryIT {

  private static final String MODULE_ID = "c8-cockpit";

  private static final Duration INSIDE_THE_WINDOW = Duration.ofMinutes(1);

  private static final Duration AFTER_THE_WINDOW = Duration.ofMinutes(11);

  private static final Duration WAITING_FOR_THE_CLUSTER = Duration.ofMinutes(4);

  @Container
  static final GenericContainer<?> CAMUNDA = ClusterUnderTest
      .cluster("removed-history")
      .withEnv("CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_HISTORY_DEFAULTHISTORYTTL", "PT20S")
      .withEnv("CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_HISTORY_MINHISTORYCLEANUPINTERVAL", "PT2S")
      .withEnv("CAMUNDA_DATA_SECONDARYSTORAGE_RDBMS_HISTORY_MAXHISTORYCLEANUPINTERVAL", "PT5S");

  @DynamicPropertySource
  static void theClusterAndTheCockpitServer(
      final DynamicPropertyRegistry registry) {

    registry.add("vanillabp.adapters.c8.rest-address", () -> ClusterUnderTest.restAddress(CAMUNDA));
    registry.add("vanillabp.adapters.c8.grpc-address", () -> ClusterUnderTest.grpcAddress(CAMUNDA));
    registry.add("vanillabp.cockpit.rest.base-url", CockpitServer::baseUrl);

  }

  @Autowired
  private TestWorkflowService workflowService;

  @Autowired
  private TestAggregateRepository aggregates;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private Camunda8ClientFactoryRegistry clientFactories;

  @Autowired
  private WorkflowElection election;

  @Autowired
  private BusinessCockpitExtension extension;

  @Autowired
  private JdbcTemplate database;

  private final PhaseOperationRegistry operations = new PhaseOperationRegistry();

  private final ListAppender<ILoggingEvent> linesOfTheExtension = new ListAppender<>();

  @BeforeEach
  public void listenToTheExtension() {

    extension.registerOperations(operations);
    linesOfTheExtension.start();
    ((Logger) LoggerFactory.getLogger(BusinessCockpitExtension.class)).addAppender(linesOfTheExtension);

  }

  @AfterEach
  public void stopListening() {

    ((Logger) LoggerFactory.getLogger(BusinessCockpitExtension.class)).detachAppender(linesOfTheExtension);

  }

  @Test
  @DisplayName("A change of a workflow whose history was removed ends its entry, on a quiet cluster only after a day")
  public void aChangeOfARemovedWorkflowEndsItsEntry() {

    final var aggregate = aStartedWorkflow("Lena");
    final var start = theStartOf(aggregate);
    final var userTaskId = complete(aggregate);
    theClusterRemoves(start);
    // as if the version had never been written down, which is what makes the storage necessary
    database.update("UPDATE VANILLABP_TASK_DELIVERY SET PROCESS_VERSION = NULL WHERE RECORD_KIND = 'WORKFLOW_START'");

    // a quiet cluster and a workflow of today: the storage may be behind, so nothing changes
    comesAgain(aggregate, INSIDE_THE_WINDOW);
    isBlocked(aggregate, AFTER_THE_WINDOW);

    // a quiet cluster and a workflow of the day before yesterday
    theRowSaysTheWorkflowStarted(Duration.ofDays(2));
    comesAgain(aggregate, INSIDE_THE_WINDOW);
    isDropped(aggregate, AFTER_THE_WINDOW, "more than a day ago");
    // which says nothing about its user task, nor about an aggregate which never had a workflow
    assertThrows(
        PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOfTheTask(aggregate, userTaskId, AFTER_THE_WINDOW));
    assertThrows(
        PhaseTwoPermanentFailure.class,
        () -> dispatch(BusinessCockpitOperations.publishWorkflowEvent(), "4711", Map.of(), AFTER_THE_WINDOW));

    // a later workflow, so the exporter is past the removed one, and its age does not matter
    theRowSaysTheWorkflowStarted(Duration.ZERO);
    final var later = theStartOf(aStartedWorkflow("Marta"));
    await().atMost(WAITING_FOR_THE_CLUSTER).until(() -> theStorageHolds(later));
    isDropped(aggregate, INSIDE_THE_WINDOW, "it holds one which started later");
    assertDoesNotThrow(() -> dispatchTheChangeOfTheTask(aggregate, userTaskId, INSIDE_THE_WINDOW));
    assertThrows(
        PhaseTwoPermanentFailure.class,
        () -> dispatch(BusinessCockpitOperations.publishWorkflowEvent(), "4711", Map.of(), AFTER_THE_WINDOW));

    // and the whole way, from the application through its outbox
    linesOfTheExtension.list.clear();
    transactions.executeWithoutResult(status -> {
      final var attached = aggregates.findById(aggregate.getId()).orElseThrow();
      attached.setCustomer("Lena the second");
      workflowService.businessCockpit().aggregateChanged(attached);
    });
    await().atMost(Duration.ofMinutes(1)).until(() -> warnings().size() == 1);
    assertTrue(warnings().getFirst().contains("Dropping the change of aggregate '%s'".formatted(aggregate.getId())));
    await()
        .atMost(Duration.ofMinutes(1))
        .untilAsserted(
            () -> assertEquals(
                List.of(), database
                    .queryForList(
                        "SELECT STATUS FROM VANILLABP_PHASE_TWO_OUTBOX WHERE AGGREGATE_ID = ? AND STATUS <> 'DONE'",
                        String.class, String.valueOf(aggregate.getId()))));

  }

  private TestAggregate aStartedWorkflow(
      final String customer) {

    return transactions
        .execute(status -> {
          final var aggregate = new TestAggregate();
          aggregate.setCustomer(customer);
          return workflowService.processes().startWorkflow(aggregate);
        });

  }

  private String theStartOf(
      final TestAggregate aggregate) {

    return await()
        .atMost(WAITING_FOR_THE_CLUSTER)
        .until(
            () -> election
                .workflowStartOf(MODULE_ID, TestWorkflowService.BPMN_PROCESS_ID, aggregate.getId())
                .map(WorkflowStart::workflowId)
                .orElse(null),
            workflowId -> workflowId != null);

  }

  private String complete(
      final TestAggregate aggregate) {

    final var userTaskId = await()
        .atMost(WAITING_FOR_THE_CLUSTER)
        .until(
            () -> client()
                .newUserTaskSearchRequest()
                .filter(filter -> filter.state(UserTaskState.CREATED))
                .send()
                .join()
                .items(),
            tasks -> !tasks.isEmpty())
        .getFirst()
        .getUserTaskKey();
    transactions
        .executeWithoutResult(
            status -> workflowService
                .processes()
                .completeUserTask(
                    aggregates.findById(aggregate.getId()).orElseThrow(), String.valueOf(userTaskId)));
    return String.valueOf(userTaskId);

  }

  private void theClusterRemoves(
      final String workflowId) {

    await().atMost(WAITING_FOR_THE_CLUSTER).until(() -> theStorageHolds(workflowId));
    await().atMost(WAITING_FOR_THE_CLUSTER).until(() -> !theStorageHolds(workflowId));

  }

  private boolean theStorageHolds(
      final String workflowId) {

    try {
      client().newProcessInstanceGetRequest(Long.parseLong(workflowId)).send().join();
      return true;
    } catch (final RuntimeException e) {
      if (!Camunda8Errors.notFound(e)) {
        throw e;
      }
      return false;
    }

  }

  private CamundaClient client() {

    return clientFactories.getFactory("c8").getClient();

  }

  private void theRowSaysTheWorkflowStarted(
      final Duration ago) {

    database
        .update(
            "UPDATE VANILLABP_TASK_DELIVERY SET RECORDED_AT = ? WHERE RECORD_KIND = 'WORKFLOW_START'",
            LocalDateTime.now(ZoneOffset.UTC).minus(ago));

  }

  private void comesAgain(
      final TestAggregate aggregate,
      final Duration waited) {

    assertThrows(PhaseTwoRetryLater.class, () -> dispatchTheChangeOf(aggregate, waited));

  }

  private void isBlocked(
      final TestAggregate aggregate,
      final Duration waited) {

    assertThrows(PhaseTwoPermanentFailure.class, () -> dispatchTheChangeOf(aggregate, waited));

  }

  private void isDropped(
      final TestAggregate aggregate,
      final Duration waited,
      final String why) {

    linesOfTheExtension.list.clear();
    assertDoesNotThrow(() -> dispatchTheChangeOf(aggregate, waited));
    assertEquals(1, warnings().size(), warnings().toString());
    assertTrue(warnings().getFirst().contains(why), warnings().toString());

  }

  private List<String> warnings() {

    return List
        .copyOf(linesOfTheExtension.list)
        .stream()
        .filter(line -> line.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .toList();

  }

  private void dispatchTheChangeOf(
      final TestAggregate aggregate,
      final Duration waited) {

    dispatch(
        BusinessCockpitOperations.publishWorkflowEvent(), String.valueOf(aggregate.getId()), Map.of(), waited);

  }

  private void dispatchTheChangeOfTheTask(
      final TestAggregate aggregate,
      final String userTaskId,
      final Duration waited) {

    dispatch(
        BusinessCockpitOperations.publishUserTaskEvent(), String.valueOf(aggregate.getId()),
        Map.of(BusinessCockpitOperations.ARG_USER_TASK_ID, userTaskId), waited);

  }

  /**
   * Dispatches an entry for a change which happened that long ago. The outbox does not count an entry
   * as attempted if it came back because the BPMS had not written the workflow.
   */
  private void dispatch(
      final PhaseOperation operation,
      final String aggregateId,
      final Map<String, String> whatItNames,
      final Duration waited) {

    final var args = new LinkedHashMap<>(whatItNames);
    args.put(BusinessCockpitOperations.ARG_EVENT_KIND, "UPDATED");
    args.put(BusinessCockpitOperations.ARG_EVENT_ID, "event-1");
    args.put(BusinessCockpitOperations.ARG_TIMESTAMP, OffsetDateTime.now().minus(waited).toString());
    args.put(BusinessCockpitOperations.ARG_RESOLVED_WHEN_DISPATCHED, "true");
    final var entry = PhaseTwoCall
        .of(operation, MODULE_ID, TestWorkflowService.BPMN_PROCESS_ID, aggregateId, "c8", args);
    transactions
        .executeWithoutResult(
            status -> operations.dispatchFor(operation.name()).orElseThrow().dispatch(entry, false));

  }

}
