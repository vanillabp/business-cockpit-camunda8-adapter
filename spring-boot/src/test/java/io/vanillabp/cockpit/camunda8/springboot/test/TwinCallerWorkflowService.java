package io.vanillabp.cockpit.camunda8.springboot.test;

import java.util.Map;

import org.springframework.stereotype.Service;

import io.vanillabp.spi.cockpit.usertask.PrefilledUserTaskDetails;
import io.vanillabp.spi.cockpit.usertask.UserTaskDetails;
import io.vanillabp.spi.cockpit.usertask.UserTaskDetailsProvider;
import io.vanillabp.spi.cockpit.workflow.PrefilledWorkflowDetails;
import io.vanillabp.spi.cockpit.workflow.WorkflowDetails;
import io.vanillabp.spi.cockpit.workflow.WorkflowDetailsProvider;
import io.vanillabp.spi.process.ProcessService;
import io.vanillabp.spi.service.BpmnProcess;
import io.vanillabp.spi.service.WorkflowService;

/**
 * The calling case of two which both have an aggregate of their own.
 */
@Service
@WorkflowService(workflowAggregateClass = TwinCallerAggregate.class,
    bpmnProcess = @BpmnProcess(bpmnProcessId = TwinCallerWorkflowService.BPMN_PROCESS_ID))
public class TwinCallerWorkflowService {

  /** The process a case of this service is. */
  public static final String BPMN_PROCESS_ID = "TwinCallerProcess";

  private final ProcessService<TwinCallerAggregate> processService;

  public TwinCallerWorkflowService(
      final ProcessService<TwinCallerAggregate> processService) {

    this.processService = processService;

  }

  /**
   * @return The process service, so that a test can start a case
   */
  public ProcessService<TwinCallerAggregate> processes() {

    return processService;

  }


  /**
   * @param aggregate The workflow aggregate
   * @param prefilled What the cluster knew about the workflow
   * @return The enriched details
   */
  @WorkflowDetailsProvider
  public WorkflowDetails workflowDetails(
      final TwinCallerAggregate aggregate,
      final PrefilledWorkflowDetails prefilled) {

    prefilled.setDetails(Map.of("twin", "caller-%s".formatted(aggregate.getId())));
    return prefilled;

  }

  /**
   * @param aggregate The workflow aggregate
   * @param prefilled What the cluster knew about the task
   * @return The enriched details
   */
  @UserTaskDetailsProvider(taskDefinition = "twinFinish")
  public UserTaskDetails task(
      final TwinCallerAggregate aggregate,
      final PrefilledUserTaskDetails prefilled) {

    prefilled.setDetails(Map.of("twin", "caller-%s".formatted(aggregate.getId())));
    return prefilled;

  }

}
