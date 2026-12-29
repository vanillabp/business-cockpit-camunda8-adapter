package io.vanillabp.cockpit.camunda8;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.LinkedList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;

import io.camunda.client.api.worker.JobWorker;
import io.camunda.client.api.worker.JobWorkerBuilderStep1.JobWorkerBuilderStep3;
import io.camunda.client.api.worker.JobWorkerMetrics;
import io.vanillabp.camunda8.client.Camunda8AdapterConfiguration;
import io.vanillabp.camunda8.client.Camunda8AdapterConfiguration.JobLease;
import io.vanillabp.camunda8.client.Camunda8ClientFactory;
import io.vanillabp.camunda8.client.Camunda8ClientFactoryRegistry;
import io.vanillabp.camunda8.client.Camunda8WorkerKeys;
import io.vanillabp.camunda8.client.Camunda8WorkerSettings;
import io.vanillabp.camunda8.observability.Camunda8Metrics;
import io.vanillabp.camunda8.wiring.Camunda8MultiInstance;
import io.vanillabp.camunda8.wiring.Camunda8WorkerSettingsResolver;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitDeployments.WiredListener;
import io.vanillabp.cockpit.extension.spi.BusinessCockpitEventPublisher;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * What a worker this extension opens carries, and what it deliberately does not.
 * <p>
 * It carries two things which the client built by the adapter cannot pass on. One is the stream
 * timeout, which the client has no setting for. The other is the job counters, which exist per
 * worker because they carry the job type. So an operator sees these workers next to the
 * adapter's own, and not a gap where they should be.
 * <p>
 * It carries a third thing if the adapter's configuration asks for it: a lease on every
 * activation. That is one call to the same adapter. So the tests here check that the extension
 * asked, and let the adapter answer whether the release line has a lease at all.
 * <p>
 * What the ADAPTER level says about streaming, polling, the jobs a worker may hold and the time of
 * a request is set on the client, where an environment variable can still overrule it. A worker
 * which set any of them again would silently beat that environment variable. So the test checks
 * that those four setters stay untouched. A value for the WORKFLOW MODULE is set on the worker,
 * as the adapter does it for its own workers. What is written for a workflow or a task is about
 * the methods of the application, and does not reach a worker of this extension.
 */
@ExtendWith(SuppressOutputExtension.class)
public class Camunda8CockpitWorkerOptionsTest {

  private static final String ADAPTER_ID = "c8";

  private static final String MODULE_ID = "cockpit-module";

  private static final String PROCESS_ID = "CockpitProcess";

  private static final String LISTENER_TYPE = Camunda8CockpitListeners.listenerTypeOf(PROCESS_ID);

  private final Camunda8AdapterConfiguration configuration = new Camunda8AdapterConfiguration();

  private final JobWorkerBuilderStep3 builder = mock(
      JobWorkerBuilderStep3.class, Answers.RETURNS_SELF);

  private final Camunda8ClientFactoryRegistry clientFactories = mock(
      Camunda8ClientFactoryRegistry.class, RETURNS_DEEP_STUBS);

  private final Camunda8CockpitDeployments deployments = new Camunda8CockpitDeployments();

  /** Which worker the adapter's counters were asked for, as "adapter id / job type". */
  private final List<String> countersAskedFor = new LinkedList<>();

  private final JobWorkerMetrics countersOfThisWorker = mock(JobWorkerMetrics.class);

  private final Camunda8Metrics metrics = new Camunda8Metrics() {

    @Override
    public JobWorkerMetrics workerMetrics(
        final String adapterId,
        final String jobType) {

      countersAskedFor.add("%s / %s".formatted(adapterId, jobType));
      return countersOfThisWorker;

    }

  };

  private Camunda8CockpitWorkers workers;

  @BeforeEach
  public void aWiredWorkflowModule() {

    // what the adapter is configured with: the three values below belong to its client, the
    // stream timeout of a single test belongs to the worker
    configuration.setStreamEnabled(Boolean.TRUE);
    configuration.setPollInterval(Duration.ofMillis(250));
    configuration.setRequestTimeout(Duration.ofSeconds(20));

    final var factory = clientFactories.getFactory(ADAPTER_ID);
    when(factory.getConfiguration()).thenReturn(configuration);
    // the levels below the adapter say nothing, unless a test says otherwise
    when(factory.getWorkerSettingsResolver())
        .thenReturn((
            workflowModuleId,
            bpmnProcessId,
            taskDefinition) -> Camunda8WorkerSettings.ofTheAdapter(ADAPTER_ID, configuration));
    when(factory.getClient().newWorker().jobType(LISTENER_TYPE).handler(any())).thenReturn(builder);
    when(builder.open()).thenReturn(mock(JobWorker.class));

    deployments
        .register(
            ADAPTER_ID,
            MODULE_ID,
            new WiredListener(LISTENER_TYPE, PROCESS_ID, PROCESS_ID, PROCESS_ID, null, null, "loanId"));

    workers = new Camunda8CockpitWorkers(
        new Camunda8Clients(clientFactories, null), deployments, metrics, () -> null);

  }

  @Test
  @DisplayName("A worker is locked for what the adapter resolves as job-timeout of the workflow module")
  public void theLockIsWhatTheAdapterResolves() {

    when(clientFactories.getFactory(ADAPTER_ID).getJobTimeoutResolver())
        .thenReturn((
            workflowModuleId,
            bpmnProcessId,
            taskDefinition) -> MODULE_ID.equals(workflowModuleId) && (bpmnProcessId == null) && (taskDefinition == null)
                ? Duration.ofMinutes(7)
                : Duration.ofSeconds(1));

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    verify(builder).timeout(Duration.ofMinutes(7));

  }

  /**
   * What the configuration of the adapter says at one level about its workers.
   */
  private static Camunda8WorkerKeys keysOf(
      final Camunda8WorkerKeys.Level level,
      final String section,
      final int maxJobsActive,
      final JobLease jobLease) {

    return new Camunda8WorkerKeys(
        level, section, maxJobsActive, Duration.ofMillis(maxJobsActive), Duration
            .ofSeconds(maxJobsActive), true, Duration.ofHours(1), Duration.ofMinutes(5), jobLease, section);

  }

  /**
   * The configuration of an application which says something at every level. Each level has a
   * number of its own, so a test sees which one arrived.
   */
  private Camunda8WorkerSettingsResolver everyLevelSaysSomething() {

    final var perModule = keysOf(Camunda8WorkerKeys.Level.WORKFLOW_MODULE, "of-the-module", 3, JobLease.USE);
    final var perWorkflow = keysOf(Camunda8WorkerKeys.Level.WORKFLOW, "of-the-workflow", 2, JobLease.DO_NOT_USE);
    final var perTask = keysOf(Camunda8WorkerKeys.Level.TASK, "of-the-task", 1, JobLease.DO_NOT_USE);
    return (
        workflowModuleId,
        bpmnProcessId,
        taskDefinition) -> {
      final var levels = new LinkedList<Camunda8WorkerKeys>();
      if (taskDefinition != null) {
        levels.add(perTask);
      }
      if (bpmnProcessId != null) {
        levels.add(perWorkflow);
      }
      if (MODULE_ID.equals(workflowModuleId)) {
        levels.add(perModule);
      }
      levels.add(configuration.workerKeys(ADAPTER_ID));
      return Camunda8WorkerSettings.resolve(levels);
    };

  }

  @Test
  @DisplayName("A worker follows what the adapter is told for the workflow module")
  public void theWorkerFollowsTheWorkflowModule() {

    when(clientFactories.getFactory(ADAPTER_ID).getWorkerSettingsResolver()).thenReturn(everyLevelSaysSomething());
    configuration.setJobLease(JobLease.DO_NOT_USE);

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    verify(builder).maxJobsActive(3);
    verify(builder).pollInterval(Duration.ofMillis(3));
    verify(builder).requestTimeout(Duration.ofSeconds(3));
    verify(builder).streamTimeout(Duration.ofHours(1));
    verify(builder).name("of-the-module");
    assertEquals(
        Camunda8WorkerSettings
            .resolve(List.of(keysOf(Camunda8WorkerKeys.Level.WORKFLOW_MODULE, "of-the-module", 3, JobLease.USE)))
            .leasesItsJobs(),
        theWorkerAskedForALease(),
        "the lease follows the workflow module as well, where the line has one");

  }

  @Test
  @DisplayName("One job at a time for a user task or its workflow does not slow down the reports about it")
  public void whatIsWrittenForATaskIsAboutTheApplicationsOwnMethod() {

    // two processes with the same form reference share one worker, and the application wrote a
    // value for the user task. The value is about the method behind the task
    final var form = Camunda8CockpitListeners.listenerTypeOf("approve");
    for (final var process : List.of(PROCESS_ID, "AnotherProcess")) {
      deployments
          .register(
              ADAPTER_ID, MODULE_ID,
              new WiredListener(form, process, process, "Approve", null, null, "loanId", "approve"));
    }
    final var workerOfTheForm = mock(JobWorkerBuilderStep3.class, Answers.RETURNS_SELF);
    when(workerOfTheForm.open()).thenReturn(mock(JobWorker.class));
    final var factory = clientFactories.getFactory(ADAPTER_ID);
    when(factory.getClient().newWorker().jobType(form).handler(any())).thenReturn(workerOfTheForm);
    when(factory.getWorkerSettingsResolver()).thenReturn(everyLevelSaysSomething());
    final var publisher = mock(BusinessCockpitEventPublisher.class);
    workers = new Camunda8CockpitWorkers(
        new Camunda8Clients(clientFactories, null), deployments, metrics, () -> publisher);

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    verify(workerOfTheForm).maxJobsActive(3);
    verify(workerOfTheForm, never()).maxJobsActive(1);
    verify(workerOfTheForm, never()).maxJobsActive(2);

  }

  @Test
  @DisplayName("A worker is counted by the adapter, with its own request timeout")
  public void theAdapterCountsTheWorker() {

    try (final var factory = new Camunda8ClientFactory(ADAPTER_ID, new Camunda8AdapterConfiguration())) {
      final var adapterOfThisCluster = spy(factory);
      final var client = clientFactories.getFactory(ADAPTER_ID).getClient();
      doReturn(client).when(adapterOfThisCluster).getClient();
      adapterOfThisCluster.provideWorkerSettingsResolver(everyLevelSaysSomething());
      when(clientFactories.getFactory(ADAPTER_ID)).thenReturn(adapterOfThisCluster);
      workers = new Camunda8CockpitWorkers(
          new Camunda8Clients(clientFactories, null), deployments, metrics, () -> null);

      workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

      // the adapter holds these against its connection pool and against the shutdown grace
      assertEquals(1, adapterOfThisCluster.countTheOpenWorkers());
      assertEquals(
          Duration.ofSeconds(3), adapterOfThisCluster.longestRequestTimeoutOfTheOpenWorkers(Duration.ofMillis(1)));
    }

  }

  @Test
  @DisplayName("A worker gets the configured stream-timeout and the counters of its adapter id")
  public void theWorkerCarriesWhatTheClientCannotPassOn() {

    configuration.setStreamTimeout(Duration.ofMinutes(30));

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    verify(builder).streamTimeout(Duration.ofMinutes(30));
    verify(builder).metrics(countersOfThisWorker);
    assertEquals(List.of("c8 / %s".formatted(LISTENER_TYPE)), countersAskedFor);
    whatBelongsToTheClientStayedThere();

  }

  @Test
  @DisplayName("Without a configured stream-timeout the worker is still counted")
  public void withoutAStreamTimeoutOnlyTheCountersArrive() {

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    verify(builder, never()).streamTimeout(any());
    verify(builder).metrics(countersOfThisWorker);
    assertEquals(List.of("c8 / %s".formatted(LISTENER_TYPE)), countersAskedFor);
    whatBelongsToTheClientStayedThere();

  }

  @Test
  @DisplayName("A worker leases its activations where the adapter's configuration asks for it")
  public void theWorkerLeasesWhatTheAdapterLeases() {

    configuration.setJobLease(JobLease.USE);

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    // the adapter answers whether that ends in a lease, because only a client of line 8.10 and
    // newer has one. So the expected answer comes from the adapter, and this test checks that
    // the extension asked, not what the answer was
    assertEquals(
        configuration.leasesItsJobs(),
        theWorkerAskedForALease(),
        "the worker asked for a lease where the adapter says its line and its configuration have one");

  }

  @Test
  @DisplayName("A worker asks for no lease where the adapter's configuration says not to")
  public void theWorkerLeasesNothingWhereTheAdapterDoesNot() {

    configuration.setJobLease(JobLease.DO_NOT_USE);

    workers.open(ADAPTER_ID, MODULE_ID, new Camunda8MultiInstance.Registry());

    assertFalse(theWorkerAskedForALease(), "the worker asked for a lease nobody configured");

  }

  /**
   * Whether the builder was asked for a lease, read from the recorded calls and not with a
   * <code>verify</code>.
   * <p>
   * The method exists on the client of line 8.10 and on no earlier one. Calling it here would not
   * compile on the other lines, which run this test too. But every line has the name of the
   * call.
   */
  private boolean theWorkerAskedForALease() {

    return mockingDetails(builder)
        .getInvocations()
        .stream()
        .anyMatch(call -> "withLease".equals(call.getMethod().getName()));

  }

  /**
   * The four settings every worker inherits from the client the adapter built. A worker of this
   * extension must not name any of them, or the environment variables which may overrule the
   * client lose against a value nobody sees.
   */
  private void whatBelongsToTheClientStayedThere() {

    verify(builder, never()).streamEnabled(anyBoolean());
    verify(builder, never()).pollInterval(any());
    verify(builder, never()).requestTimeout(any());
    verify(builder, never()).maxJobsActive(anyInt());

  }

}
