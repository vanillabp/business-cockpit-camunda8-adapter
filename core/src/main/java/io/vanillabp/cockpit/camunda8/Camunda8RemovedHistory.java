package io.vanillabp.cockpit.camunda8;

import io.camunda.client.CamundaClient;
import io.vanillabp.camunda8.client.Camunda8Errors;
import io.vanillabp.camunda8.client.Camunda8Trail;

/**
 * Tells a record the searchable storage of a cluster removed from one the exporter has not written
 * yet. Both are missing, and the cluster does not say which of the two it is.
 * <p>
 * The keys answer it. A partition counts its keys upwards, and its exporter writes the records in the
 * order in which the engine made them. So if the storage holds a workflow of the same partition with a
 * larger key, the exporter is past the smaller one. A record which is missing then was there before,
 * and the cluster removed it. No clock and no property is needed for this.
 * <p>
 * On a cluster where nothing started since, there is no larger key. Then nothing here can tell.
 */
class Camunda8RemovedHistory {

  /** A key holds the number of its partition above this many bits, and a counter below them. */
  private static final int BITS_OF_THE_COUNTER = 51;

  /**
   * How many of the latest workflows are looked at. A cluster spreads its workflows over its
   * partitions, so the partition asked for is among them.
   */
  private static final int LATEST_WORKFLOWS = 100;

  private final CamundaClient client;

  Camunda8RemovedHistory(
      final CamundaClient client) {

    this.client = client;

  }

  /**
   * Whether the exporter is past this key and the storage holds no such workflow.
   *
   * @param workflowKey The key of a workflow which existed
   * @return Whether the cluster removed it
   */
  boolean removedTheWorkflow(
      final long workflowKey) {

    // the order counts: a record written between the two requests is found by the second one
    return theExporterIsPast(workflowKey) && !holdsTheWorkflow(workflowKey);

  }

  /**
   * Whether the exporter is past this key and the storage holds no such user task.
   * <p>
   * This alone proves nothing. The storage may keep user tasks in another index than workflows, and
   * the later workflow may become visible first. So ask {@link #removedTheWorkflow} about the workflow
   * of the task as well.
   *
   * @param userTaskKey The key of a user task which existed
   * @return Whether the task is missing although the exporter is past it
   */
  boolean missesTheUserTask(
      final long userTaskKey) {

    return theExporterIsPast(userTaskKey) && !holdsTheUserTask(userTaskKey);

  }

  /**
   * Whether the storage holds this workflow, no matter whether it ended.
   *
   * @param workflowKey The key of the workflow
   * @return Whether there is a record of it
   */
  boolean holdsTheWorkflow(
      final long workflowKey) {

    return isFound(() -> Camunda8Trail.call(client.newProcessInstanceGetRequest(workflowKey),
        "GetProcessInstance {}, to see whether its history was removed", workflowKey));

  }

  private boolean holdsTheUserTask(
      final long userTaskKey) {

    return isFound(() -> Camunda8Trail.call(client.newUserTaskGetRequest(userTaskKey),
        "GetUserTask {}, to see whether its history was removed", userTaskKey));

  }

  private boolean theExporterIsPast(
      final long key) {

    return Camunda8Trail.call(client
        .newProcessInstanceSearchRequest()
        .sort(sort -> sort.startDate().desc())
        .page(page -> page.limit(LATEST_WORKFLOWS)),
        "SearchProcessInstances for the latest ones, to see whether the exporter is past {}", key)
        .items()
        .stream()
        .anyMatch(workflow -> (workflow.getProcessInstanceKey() > key) && (partitionOf(
            workflow.getProcessInstanceKey()) == partitionOf(key)));

  }

  private static long partitionOf(
      final long key) {

    return key >> BITS_OF_THE_COUNTER;

  }

  private static boolean isFound(
      final Runnable read) {

    try {
      read.run();
      return true;
    } catch (final RuntimeException e) {
      if (!Camunda8Errors.notFound(e)) {
        throw e;
      }
      return false;
    }

  }

}
