package io.vanillabp.cockpit.camunda8;

import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.vanillabp.integration.extension.spi.handler.ExtensionHandlers;
import io.vanillabp.integration.extension.spi.resolver.TaskDeliveryLogResolver;
import io.vanillabp.integration.spi.TaskDelivery;

/**
 * When a workflow started, as VanillaBP wrote it down. {@code WorkflowElection#workflowStartOf}
 * names the workflow and not the moment, so the row is read from the delivery log itself. Neither
 * asks the BPMS.
 */
public class Camunda8WorkflowStartMoments {

  private static final Logger logger = LoggerFactory.getLogger(Camunda8WorkflowStartMoments.class);

  private final Supplier<TaskDeliveryLogResolver> deliveryLogs;

  private final Supplier<ExtensionHandlers> handlers;

  /**
   * Creates the reader. Both arguments are asked for when a moment is read and not now, because the
   * platform builds them from beans which are made later.
   *
   * @param deliveryLogs Names the delivery log of a workflow aggregate
   * @param handlers Names the workflow aggregate of a BPMN process
   */
  public Camunda8WorkflowStartMoments(
      final Supplier<TaskDeliveryLogResolver> deliveryLogs,
      final Supplier<ExtensionHandlers> handlers) {

    this.deliveryLogs = deliveryLogs;
    this.handlers = handlers;

  }

  /**
   * When this workflow started.
   *
   * @param workflowModuleId The workflow module
   * @param bpmnProcessIds The BPMN processes the workflow may have been started with
   * @param workflowAggregateId The aggregate's id, serialized
   * @param workflowId The id of the workflow. The row of another workflow of the aggregate does not
   *          count
   * @return The moment, or empty where VanillaBP holds no row of this start or cannot read it
   */
  public Optional<Instant> startOf(
      final String workflowModuleId,
      final Collection<String> bpmnProcessIds,
      final String workflowAggregateId,
      final String workflowId) {

    try {
      for (final var bpmnProcessId : bpmnProcessIds) {
        final var startedAt = handlers
            .get()
            .workflowAggregateOf(workflowModuleId, bpmnProcessId)
            .map(aggregate -> deliveryLogs.get().resolveFor(aggregate))
            .flatMap(log -> log.workflowStartOf(workflowModuleId, bpmnProcessId, workflowAggregateId))
            .filter(start -> Objects.equals(start.workflowId(), workflowId))
            .map(TaskDelivery::recordedAt);
        if (startedAt.isPresent()) {
          return startedAt;
        }
      }
    } catch (final RuntimeException e) {
      // a moment nobody can read is a moment nobody knows, and the change waits as it did before
      logger
          .debug(
              "Could not read when workflow '{}' of aggregate '{}' started", workflowId, workflowAggregateId, e);
    }
    return Optional.empty();

  }

}
