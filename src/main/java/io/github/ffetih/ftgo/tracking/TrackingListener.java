package io.github.ffetih.ftgo.tracking;

import io.github.ffetih.ftgo.courier.DeliveryArrived;
import io.github.ffetih.ftgo.courier.DeliveryAssigned;
import io.github.ffetih.ftgo.courier.DeliveryPickedUp;
import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.order.OrderCancelled;
import io.github.ffetih.ftgo.order.OrderPreparationStarted;
import io.github.ffetih.ftgo.order.OrderReady;
import io.github.ffetih.ftgo.order.OrderReceived;
import io.github.ffetih.ftgo.payment.PaymentCancelled;
import io.github.ffetih.ftgo.payment.PaymentConfirmationNeeded;
import io.github.ffetih.ftgo.payment.PaymentDeclined;
import io.github.ffetih.ftgo.payment.PaymentReceived;
import io.github.ffetih.ftgo.payment.PaymentRefundRefused;
import io.github.ffetih.ftgo.payment.PaymentRefunded;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

/** Collects what the other modules say. They do not know that somebody listens. */
@Component
class TrackingListener {

  private final TrackingRepository repository;

  private final TrackingStreams streams;

  TrackingListener(TrackingRepository repository, TrackingStreams streams) {
    this.repository = repository;
    this.streams = streams;
  }

  @ApplicationModuleListener
  void on(OrderReceived event) {
    add(event.orderId(), Step.RECEIVED, event.restaurantName(), event.at());
  }

  @ApplicationModuleListener
  void on(PaymentConfirmationNeeded event) {
    add(event.reference(), Step.CONFIRMATION_NEEDED, null, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentReceived event) {
    add(event.reference(), Step.PAID, null, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentDeclined event) {
    add(event.reference(), Step.PAYMENT_DECLINED, null, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentCancelled event) {
    add(event.reference(), Step.NOTHING_PAID, null, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentRefunded event) {
    add(event.reference(), Step.MONEY_BACK, null, event.at());
  }

  @ApplicationModuleListener
  void on(PaymentRefundRefused event) {
    add(event.reference(), Step.MONEY_NOT_BACK, null, event.at());
  }

  @ApplicationModuleListener
  void on(OrderAccepted event) {
    add(event.orderId(), Step.ACCEPTED, event.readyBy().toString(), event.at());
  }

  @ApplicationModuleListener
  void on(OrderPreparationStarted event) {
    add(event.orderId(), Step.PREPARING, null, event.at());
  }

  @ApplicationModuleListener
  void on(OrderReady event) {
    add(event.orderId(), Step.READY, null, event.at());
  }

  @ApplicationModuleListener
  void on(OrderCancelled event) {
    add(event.orderId(), Step.CANCELLED, null, event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryAssigned event) {
    add(event.orderId(), Step.COURIER_FOUND, event.courierFirstName(), event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryPickedUp event) {
    add(event.orderId(), Step.ON_THE_WAY, null, event.at());
  }

  @ApplicationModuleListener
  void on(DeliveryArrived event) {
    add(event.orderId(), Step.DELIVERED, null, event.at());
  }

  /** Tells the browsers only after the commit, before that they could not read it. */
  private void add(long orderId, Step step, String detail, Instant at) {
    if (repository.add(orderId, step, detail, at)) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

        @Override
        public void afterCommit() {
          streams.refresh(orderId);
        }

      });
    }
  }

}
