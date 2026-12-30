package io.vanillabp.cockpit.camunda8.springboot.test;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * The store of the called case of the twins.
 */
public interface TwinCalledAggregateRepository extends JpaRepository<TwinCalledAggregate, String> {
}
