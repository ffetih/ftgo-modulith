package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.courier.DeliveryArrived;
import io.github.ffetih.ftgo.courier.DeliveryAssigned;
import io.github.ffetih.ftgo.courier.DeliveryPickedUp;
import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.order.OrderCancelled;
import io.github.ffetih.ftgo.order.OrderReady;
import io.github.ffetih.ftgo.order.OrderReceived;
import io.github.ffetih.ftgo.payment.PaymentDeclined;
import io.github.ffetih.ftgo.payment.PaymentReceived;
import io.github.ffetih.ftgo.payment.PaymentRefundRefused;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Writes down when something has happened. For a payment, the reference is the number of the order. */
@Component
class ReportListener {

  private final ReportRepository repository;

  ReportListener(ReportRepository repository) {
    this.repository = repository;
  }

  @ApplicationModuleListener
  void on(OrderReceived event) {
    repository.received(event.orderId(), event.restaurantId(), event.restaurantName(), event.total(), event.at());
  }

  @ApplicationModuleListener
  void on(PaymentReceived event) {
    repository.happened(event.reference(), Moment.PAID, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentDeclined event) {
    repository.happened(event.reference(), Moment.DECLINED, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentRefundRefused event) {
    repository.happened(event.reference(), Moment.REFUND_REFUSED, event.at());
  }

  @ApplicationModuleListener
  void on(OrderAccepted event) {
    repository.accepted(event.orderId(), event.readyBy(), event.at());
  }

  @ApplicationModuleListener
  void on(OrderReady event) {
    repository.happened(event.orderId(), Moment.READY, event.at());
  }

  @ApplicationModuleListener
  void on(OrderCancelled event) {
    repository.happened(event.orderId(), Moment.CANCELLED, event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryAssigned event) {
    repository.courierFound(event.orderId(), event.courierId(), event.courierFirstName(), event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryPickedUp event) {
    repository.happened(event.orderId(), Moment.PICKED_UP, event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryArrived event) {
    repository.happened(event.orderId(), Moment.DELIVERED, event.at());
  }

}
