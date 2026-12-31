package io.github.ffetih.ftgo.order;

class WrongOrderStateException extends RuntimeException {

  WrongOrderStateException(String action, OrderState state) {
    super("Cannot " + action + " an order that is " + state);
  }

}
