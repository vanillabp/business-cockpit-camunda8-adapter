package io.vanillabp.cockpit.camunda8.springboot.test;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/**
 * The case which another case calls. Its id attribute has the same name as the one of the other
 * case, and a test gives both the same number.
 */
@Entity
public class TwinCalledAggregate {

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
