package io.github.ffetih.ftgo.courier;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(schema = "couriers", name = "couriers")
class Courier {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String firstName;

  private String lastName;

  @Enumerated(EnumType.STRING)
  private CourierState state;

  /** Who is free for the longest time gets the next delivery. */
  private Instant freeSince;

  protected Courier() {
  }

  Courier(String firstName, String lastName) {
    this.firstName = firstName;
    this.lastName = lastName;
    this.state = CourierState.OFF_DUTY;
  }

  void startWork(Instant now) {
    if (state == CourierState.OFF_DUTY) {
      becomeFree(now);
    }
  }

  void stopWork() {
    if (state == CourierState.BUSY) {
      throw new NotPossibleException("Courier " + id + " still has a delivery");
    }
    state = CourierState.OFF_DUTY;
    freeSince = null;
  }

  void takeDelivery() {
    state = CourierState.BUSY;
    freeSince = null;
  }

  void becomeFree(Instant now) {
    state = CourierState.FREE;
    freeSince = now;
  }

  Long getId() {
    return id;
  }

  String getFirstName() {
    return firstName;
  }

  String getLastName() {
    return lastName;
  }

  CourierState getState() {
    return state;
  }

}
