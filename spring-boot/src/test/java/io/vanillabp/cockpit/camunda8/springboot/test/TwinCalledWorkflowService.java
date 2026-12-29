package io.vanillabp.cockpit.camunda8.springboot.test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Service;

import io.vanillabp.spi.cockpit.usertask.PrefilledUserTaskDetails;
import io.vanillabp.spi.cockpit.usertask.UserTaskDetails;
import io.vanillabp.spi.cockpit.usertask.UserTaskDetailsProvider;
import io.vanillabp.spi.cockpit.workflow.PrefilledWorkflowDetails;
import io.vanillabp.spi.cockpit.workflow.WorkflowDetails;
import io.vanillabp.spi.cockpit.workflow.WorkflowDetailsProvider;
import io.vanillabp.spi.process.ProcessService;
import io.vanillabp.spi.service.BpmnProcess;
import io.vanillabp.spi.service.TaskParam;
import io.vanillabp.spi.service.WorkflowService;
import io.vanillabp.spi.service.WorkflowStartedByBpms;

/**
 * The called case of two which both have an aggregate of their own.
 */
@Service
@WorkflowService(workflowAggregateClass = TwinCalledAggregate.class,
    bpmnProcess = @BpmnProcess(bpmnProcessId = TwinCalledWorkflowService.BPMN_PROCESS_ID))
public class TwinCalledWorkflowService {

  /** The process a case of this service is. */
  public static final String BPMN_PROCESS_ID = "TwinCalledProcess";

  private final AtomicInteger casesBuilt = new AtomicInteger();

  /** VanillaBP wants a process service for every workflow service, and this one uses none. */
  public TwinCalledWorkflowService(
      final ProcessService<TwinCalledAggregate> processService) {
  }

  /**
   * @return How many cases {@link #aCaseWithTheSameNumber} built
   */
  public int casesBuilt() {

    return casesBuilt.get();

  }

  /**
   * Builds the called case. It gets the number of the caller, which happens by itself where each
   * of the two tables counts its rows from one.
   *
   * @param idOfTheCaller The variable of the calling case
   * @return The case
   */
  @WorkflowStartedByBpms
  public TwinCalledAggregate aCaseWithTheSameNumber(
      @TaskParam("id") final String idOfTheCaller) {

    casesBuilt.incrementAndGet();
    final var aggregate = new TwinCalledAggregate();
    aggregate.setId(idOfTheCaller);
    return aggregate;

  }


  /**
   * @param aggregate The workflow aggregate
   * @param prefilled What the cluster knew about the workflow
   * @return The enriched details
   */
  @WorkflowDetailsProvider
  public WorkflowDetails workflowDetails(
      final TwinCalledAggregate aggregate,
      final PrefilledWorkflowDetails prefilled) {

    prefilled.setDetails(Map.of("twin", "called-%s".formatted(aggregate.getId())));
    return prefilled;

  }

  /**
   * @param aggregate The workflow aggregate
   * @param prefilled What the cluster knew about the task
   * @return The enriched details
   */
  @UserTaskDetailsProvider(taskDefinition = "twinCheck")
  public UserTaskDetails task(
      final TwinCalledAggregate aggregate,
      final PrefilledUserTaskDetails prefilled) {

    prefilled.setDetails(Map.of("twin", "called-%s".formatted(aggregate.getId())));
    return prefilled;

  }

}
