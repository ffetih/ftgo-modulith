package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.order.OrderCancelled;
import io.github.ffetih.ftgo.order.OrderReady;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Hears about orders after their transaction, in its own thread and its own transaction. */
@Component
class OrderListener {

  private final Dispatcher dispatcher;

  OrderListener(Dispatcher dispatcher) {
    this.dispatcher = dispatcher;
  }

  @ApplicationModuleListener
  void on(OrderAccepted event) {
    dispatcher.add(event);
  }

  @ApplicationModuleListener
  void on(OrderReady event) {
    dispatcher.foodIsReady(event.orderId());
  }

  @ApplicationModuleListener
  void on(OrderCancelled event) {
    dispatcher.cancel(event.orderId());
  }

}
