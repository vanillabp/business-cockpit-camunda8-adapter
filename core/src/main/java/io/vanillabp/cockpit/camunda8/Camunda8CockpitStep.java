package io.vanillabp.cockpit.camunda8;

import io.vanillabp.integration.spi.observability.TrailStep;

/**
 * The steps of the trail which only this extension takes. A suspension has no event on Camunda 8. The
 * extension finds it by asking the cluster ({@link Camunda8SuspensionCheck}), so the steps of that check
 * stand where a report of an event has {@code RECEIVED_FROM_BPMS}.
 */
enum Camunda8CockpitStep implements TrailStep {

  /**
   * The storage of the cluster holds no record of what a report needs. Either its exporter is behind,
   * or the record was removed.
   */
  STORAGE_HOLDS_NO_RECORD,

  /**
   * A run of the check asks one tenant of the cluster which workflows are suspended.
   */
  SUSPENSION_CHECK_STARTED,

  /**
   * The adapter was refused by the cluster because the workflow is suspended, and told this
   * extension.
   */
  SUSPENSION_FOUND_BY_ADAPTER,

  /**
   * Somebody suspended a workflow. The report about it follows.
   */
  SUSPENSION_FOUND,

  /**
   * Somebody resumed a workflow. The report about it follows.
   */
  RESUMPTION_FOUND,

  /**
   * Nothing is reported, and the line says why.
   */
  NOTHING_TO_REPORT,

  /**
   * The run is over.
   */
  SUSPENSION_CHECK_DONE

}
