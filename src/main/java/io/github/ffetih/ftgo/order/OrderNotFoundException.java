package io.github.ffetih.ftgo.order;

class OrderNotFoundException extends RuntimeException {

  OrderNotFoundException(long orderId) {
    super("There is no order " + orderId);
  }

}
