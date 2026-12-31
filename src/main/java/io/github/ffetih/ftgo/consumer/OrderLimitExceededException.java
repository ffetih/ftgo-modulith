package io.github.ffetih.ftgo.consumer;

import io.github.ffetih.ftgo.shared.Money;

public class OrderLimitExceededException extends RuntimeException {

  OrderLimitExceededException(Money total, Money limit) {
    super("The order is " + total.amount() + ", but the limit is " + limit.amount());
  }

}
