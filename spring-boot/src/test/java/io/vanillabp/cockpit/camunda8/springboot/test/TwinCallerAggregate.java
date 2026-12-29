package io.vanillabp.cockpit.camunda8.springboot.test;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * The case which calls another case. Its id attribute has the same name as the one of the other
 * case, and a test gives both the same number.
 */
@Entity
public class TwinCallerAggregate {

  @Id
  private String id;

  public String getId() {

    return id;

  }

  public void setId(
      final String id) {

    this.id = id;

  }

}
