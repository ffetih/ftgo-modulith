package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.payment.PaymentDeclined;
import io.github.ffetih.ftgo.payment.PaymentReceived;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** The number of the order is the reference of its payment. */
@Component
class PaymentListener {

  private final OrderService service;

  PaymentListener(OrderService service) {
    this.service = service;
  }

  @ApplicationModuleListener
  void on(PaymentReceived event) {
    service.paymentReceived(event.reference());
  }

  @ApplicationModuleListener
  void on(PaymentDeclined event) {
    service.paymentDeclined(event.reference());
  }

}
