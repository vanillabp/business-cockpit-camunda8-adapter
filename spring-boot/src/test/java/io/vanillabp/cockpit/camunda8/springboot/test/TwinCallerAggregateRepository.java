package io.vanillabp.cockpit.camunda8.springboot.test;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * The store of the caller case of the twins.
 */
public interface TwinCallerAggregateRepository extends JpaRepository<TwinCallerAggregate, String> {
}
