package io.vanillabp.cockpit.camunda8;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.camunda.client.api.worker.JobWorker;
import io.vanillabp.camunda8.client.Camunda8ClientFactory.WorkflowModuleShutdownRegistration;
import io.vanillabp.camunda8.client.Camunda8WorkerSettings;
import io.vanillabp.camunda8.client.Camunda8Workers;
import io.vanillabp.camunda8.observability.Camunda8Metrics;
import io.vanillabp.camunda8.wiring.Camunda8FetchVariables;
import io.vanillabp.camunda8.wiring.Camunda8MultiInstance;
import io.vanillabp.cockpit.extension.spi.BusinessCockpitEventPublisher;

/**
 * The workers this extension keeps open, one per job type of a workflow module and per Camunda
 * 8 cluster the module was deployed to.
 * <p>
 * A worker asks the cluster for the variables a report needs and for nothing else. Most of what
 * a report needs travels on the job itself, so a job which carries fewer variables is a user task
 * which appears sooner. One variable carries the id of the workflow aggregate. A worker which
 * serves user tasks asks for two more kinds. The first kind is what the details providers of those
 * tasks read with <code>&#64;TaskParam</code>. The application's Business Cockpit extension says
 * which names those are. It asks VanillaBP, per workflow module and BPMN process, which providers
 * are bound for the task. The second kind is the multi-instance context of the task. It is in the
 * variables which the adapter put into the deployed model for its own workers. So a listener job
 * carries what a provider of this process reads, and not every variable of the workflow. See
 * decision 26 in the repository's DECISIONS.md.
 * <p>
 * The pipeline starts this extension once per configured Camunda 8 adapter a module was
 * deployed to, and its processing context says which adapter that is. So a start opens the
 * workers of exactly that cluster, and they subscribe to the job types that cluster's own
 * models carry. See decision 2 in the repository's DECISIONS.md.
 * <p>
 * A worker opened here is set up the way the adapter sets up its own, so an operator reads one
 * kind of worker rather than two. The counters of these workers therefore appear next to the
 * adapter's, under the adapter id they belong to and under the listener type as their job type.
 * <p>
 * They also lease their activations where the adapter leases its own. A listener job is held
 * from the activation until the answer, so a report which outlives the lock is exactly the case the
 * lease was built for. The cluster hands the job out again, and the second run answers first. The
 * late answer of the first run is then refused and does not overwrite it. The adapter decides
 * whether a lease is asked for, not this extension. It is set in
 * <code>vanillabp.adapters.&lt;id&gt;.job-lease</code>, or for one workflow module. See decision 13
 * in the repository's DECISIONS.md.
 * <p>
 * All settings of these workers are the ones the adapter has for the WORKFLOW MODULE. What the
 * application wrote for a workflow or for a task is about its own methods, see
 * {@link #settingsOfTheWorkflowModule}.
 * <p>
 * These workers usually stop because the pipeline stops workflow processing of their module.
 * Where a shutdown never gets that far, the adapter's client factory closes them. It is told
 * they are open, and it stops what is still open before it closes the client.
 */
public class Camunda8CockpitWorkers {

  private static final Logger logger = LoggerFactory.getLogger(Camunda8CockpitWorkers.class);

  private final Camunda8Clients clients;

  private final Camunda8CockpitDeployments deployments;

  /**
   * Where the job counters of these workers go. An application without a metrics backend hands
   * in {@link Camunda8Metrics#NONE}, which measures nothing.
   */
  private final Camunda8Metrics metrics;

  private final Supplier<BusinessCockpitEventPublisher> publisher;

  /**
   * The workers of one workflow module on one cluster.
   *
   * @param adapterId The configured adapter id whose cluster they run against
   * @param workflowModuleId The workflow module they serve
   */
  private record Subscription(
                              String adapterId,
                              String workflowModuleId) {
  }

  /**
   * What one workflow module of one cluster has open.
   *
   * @param workers Its workers, in the order they were opened in
   * @param removeTheShutdownHook What takes the hook of these workers off the adapter's client
   *          factory again once they are closed
   */
  private record OpenWorkers(
                             List<JobWorker> workers,
                             WorkflowModuleShutdownRegistration removeTheShutdownHook) {
  }

  private final Map<Subscription, OpenWorkers> openWorkers = new ConcurrentHashMap<>();

  /**
   * Creates the registry of open workers. It holds none until a workflow module is wired.
   *
   * @param clients The clusters of the configured Camunda 8 adapters
   * @param deployments What this extension wired
   * @param metrics Where the job counters of these workers go
   * @param publisher Where an observed event is reported
   */
  public Camunda8CockpitWorkers(
      final Camunda8Clients clients,
      final Camunda8CockpitDeployments deployments,
      final Camunda8Metrics metrics,
      final Supplier<BusinessCockpitEventPublisher> publisher) {

    this.clients = clients;
    this.deployments = deployments;
    this.metrics = metrics;
    this.publisher = publisher;

  }

  /**
   * Opens the workers of one workflow module on one cluster.
   *
   * @param adapterId The configured adapter id the module started for
   * @param workflowModuleId The workflow module which started
   * @param multiInstances Which multi-instance elements enclose an element of that adapter's
   *          models, as the adapter collected them while it wired them
   */
  public synchronized void open(
      final String adapterId,
      final String workflowModuleId,
      final Camunda8MultiInstance.Registry multiInstances) {

    final var subscription = new Subscription(adapterId, workflowModuleId);
    if (openWorkers.containsKey(subscription)) {
      return;
    }
    final var listenersByType = deployments.listenersByTypeOf(adapterId, workflowModuleId);
    if (listenersByType.isEmpty()) {
      return;
    }
    final var cluster = clients.of(adapterId);
    final var opened = new LinkedList<JobWorker>();
    try {
      listenersByType
          .forEach((
              listenerType,
              listeners) -> opened
                  .add(open(cluster, workflowModuleId, listenerType, listeners, multiInstances)));
    } catch (final RuntimeException e) {
      // a module which is half subscribed is worse than one which is not subscribed at all. It
      // reports some of what happens and lets the rest of its listener jobs run into an
      // incident. So what was opened is closed again and the start fails
      close(opened);
      throw e;
    }
    // Where a shutdown path never reaches this extension, nothing else closes these workers and
    // the client goes down under them. The listener jobs they are serving are cut off, and the
    // activation requests they parked at the cluster stay parked. So the adapter's client
    // factory is told they are open, and it closes them before its client if it has to. The
    // hook belongs to this extension alone. The adapter's own hook is registered beside it, and
    // neither replaces the other
    final var removeTheShutdownHook = cluster
        .factory()
        .workflowModuleStarted(workflowModuleId, () -> close(adapterId, workflowModuleId));
    // noted only once every worker of the module stands, so that a failed start leaves
    // nothing behind which a later stop would try to close a second time
    openWorkers.put(subscription, new OpenWorkers(opened, removeTheShutdownHook));

  }

  /**
   * How long a listener job of this extension stays locked: the adapter's own
   * <code>job-timeout</code>, as the adapter resolves it. This extension adds no lock setting of
   * its own, so a workflow module which raised the adapter's job timeout raised it for the
   * cockpit's listeners as well. It is asked at the workflow module and not per workflow, because
   * one worker serves a job type across every process which uses it.
   */
  private static Duration lockOfAListenerJob(
      final Camunda8Clients.Cluster cluster,
      final String workflowModuleId) {

    return cluster
        .factory()
        .getJobTimeoutResolver()
        .jobTimeoutFor(workflowModuleId, null, null);

  }

  /**
   * How the workers of one workflow module are set up: what the adapter resolves for the module,
   * and for the adapter id where the module says nothing.
   * <p>
   * A value for a workflow or a task is left out on purpose. It is written for a method of the
   * application, for example <code>max-jobs-active: 1</code> for one which takes minutes. A report
   * about the same user task takes a moment and must not queue behind it. And the processes of a
   * module which use the same form share one worker here. Two different values for them would leave
   * no right answer. The adapter refuses such a pair for its own worker already, so this extension
   * needs no message of its own.
   */
  private static Camunda8WorkerSettings settingsOfTheWorkflowModule(
      final Camunda8Clients.Cluster cluster,
      final String workflowModuleId) {

    return cluster
        .factory()
        .getWorkerSettingsResolver()
        .workerSettingsFor(workflowModuleId, null, null);

  }

  private JobWorker open(
      final Camunda8Clients.Cluster cluster,
      final String workflowModuleId,
      final String listenerType,
      final List<Camunda8CockpitDeployments.WiredListener> listeners,
      final Camunda8MultiInstance.Registry multiInstances) {

    final var variables = variablesOf(workflowModuleId, listeners, multiInstances);
    var builder = cluster
        .client()
        .newWorker()
        .jobType(listenerType)
        .handler(
            new Camunda8CockpitJobHandler(
                cluster, workflowModuleId, deployments, multiInstances, publisher))
        .timeout(lockOfAListenerJob(cluster, workflowModuleId))
        .name("vanillabp-businesscockpit-%s-%s".formatted(cluster.scope().adapterId(), listenerType))
        .fetchVariables(variables);
    // set up by the adapter, like its own workers. It sets what was written for the workflow
    // module, the two timeouts of a job stream, the counters and the name. What was written at the
    // adapter level stays on the client, where an environment variable can still overrule it
    final var settings = settingsOfTheWorkflowModule(cluster, workflowModuleId);
    builder = Camunda8Workers
        .applyWorkerOptions(builder, cluster.scope().adapterId(), listenerType, settings, metrics);
    // a listener job is held from the activation until the answer, which is the case a lease
    // is for. The adapter decides whether one is asked for: it knows whether its release line
    // has a lease and what the application configured. Two components which lease the same job type
    // with different opinions starve each other
    builder = Camunda8Workers.leaseTheActivations(builder, settings);
    final var tenantId = cluster.scope().tenantIdOf(workflowModuleId);
    if (tenantId != null) {
      // with 'by-adapter': jobs of a tenant are only delivered to workers subscribing for
      // that tenant
      builder = builder.tenantId(tenantId);
    }
    logger
        .debug(
            "Camunda8[{}]: the Business Cockpit opened a worker for '{}' of workflow module '{}', fetching {}",
            cluster.scope().adapterId(), listenerType, workflowModuleId, variables);
    // opened by the adapter, which counts it. The workers of both share the connections of one
    // client, and a shutdown waits for the requests of both
    return Camunda8Workers.open(builder, cluster.factory(), settings);

  }

  /**
   * The variables one worker asks the cluster for. A worker serves one job type, and a job type
   * may sit on several elements, so the list is the union over everything the worker serves.
   * <p>
   * The names the details providers read are asked for per listener, with the BPMN process that
   * listener sits in. A worker serving user tasks of two processes therefore fetches what the
   * providers of either process read, and nothing a provider of a third process reads.
   * <p>
   * The names are asked for while the module starts and not while its models are wired. The
   * details providers are known once VanillaBP scanned the workflow services, and the adapter
   * links a called process to the multi-instance elements of its caller only after it wired
   * every process of the module.
   *
   * @param workflowModuleId The workflow module the worker serves
   * @param listeners What the worker serves
   * @param multiInstances The multi-instance elements of the adapter's models
   * @return The names, sorted so that the worker's subscription is the same after a restart
   */
  private List<String> variablesOf(
      final String workflowModuleId,
      final List<Camunda8CockpitDeployments.WiredListener> listeners,
      final Camunda8MultiInstance.Registry multiInstances) {

    final var variables = new TreeSet<>(Camunda8CockpitDeployments.aggregateIdVariablesOf(listeners));
    listeners
        .stream()
        .filter(Camunda8CockpitDeployments.WiredListener::sitsOnAUserTask)
        .forEach(listener -> {
          variables
              .addAll(
                  publisher
                      .get()
                      .variablesTheDetailsProvidersRead(
                          workflowModuleId, listener.bpmnProcessId(), listener.taskDefinition(),
                          listener.elementId()));
          // the adapter's own list for the element: the same variables its own workers ask for,
          // so the values of a round reach a details provider exactly as they reach a
          // @WorkflowTask method
          Camunda8FetchVariables
              .collect(
                  variables, listener.aggregateIdName(),
                  multiInstances.chainOf(listener.scopedBpmnProcessId(), listener.elementId()));
        });
    return List.copyOf(variables);

  }

  /**
   * Closes the workers of one workflow module on one cluster, in the reverse order they were
   * opened in.
   *
   * @param adapterId The configured adapter id the module is going down for
   * @param workflowModuleId The workflow module which is going down
   */
  public synchronized void close(
      final String adapterId,
      final String workflowModuleId) {

    final var open = openWorkers.remove(new Subscription(adapterId, workflowModuleId));
    if (open == null) {
      return;
    }
    // before the workers, and only this extension's hook. One left behind would point at
    // workers which are already closed, and the adapter would call it while it shuts down
    open.removeTheShutdownHook().close();
    close(open.workers());
    logger
        .debug(
            "Camunda8[{}]: the Business Cockpit closed its {} worker(s) of workflow module '{}'",
            adapterId, open.workers().size(), workflowModuleId);

  }

  /**
   * Closes what is open, in the reverse order it was opened in. The last worker to subscribe is
   * the first to stop.
   *
   * @param workers The workers to close
   */
  private static void close(
      final List<JobWorker> workers) {

    final var reversed = new LinkedList<>(workers);
    Collections.reverse(reversed);
    reversed.forEach(JobWorker::close);

  }

}
