package io.github.ffetih.ftgo.consumer;

import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(schema = "consumers", name = "consumers")
class Consumer {

  /** Every consumer starts with this limit for one order. */
  static final Money FIRST_LIMIT = Money.of("500.00");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  private String userId;

  private String firstName;

  private String lastName;

  @Embedded
  @AttributeOverride(name = "amount", column = @Column(name = "order_limit"))
  private Money orderLimit;

  protected Consumer() {
  }

  Consumer(String userId, String firstName, String lastName) {
    this.userId = userId;
    this.firstName = firstName;
    this.lastName = lastName;
    this.orderLimit = FIRST_LIMIT;
  }

  void checkOrder(Money total) {
    if (total.isMoreThan(orderLimit)) {
      throw new OrderLimitExceededException(total, orderLimit);
    }
  }

  Long getId() {
    return id;
  }

  String getUserId() {
    return userId;
  }

  String getFirstName() {
    return firstName;
  }

  String getLastName() {
    return lastName;
  }

  Money getOrderLimit() {
    return orderLimit;
  }

}
