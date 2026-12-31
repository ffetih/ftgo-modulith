package io.github.ffetih.ftgo.payment;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Writes down what the provider has answered, and tells the others. */
@Service
@Transactional
class PaymentResults {

  private final PaymentRepository repository;

  private final ApplicationEventPublisher events;

  PaymentResults(PaymentRepository repository, ApplicationEventPublisher events) {
    this.repository = repository;
    this.events = events;
  }

  public void charged(UUID paymentId, Charge charge) {
    var payment = repository.findById(paymentId).orElseThrow();
    var before = payment.getState();
    payment.charged(charge);
    if (before == payment.getState()) {
      return;
    }
    switch (payment.getState()) {
      case PAID -> events.publishEvent(new PaymentReceived(payment.getReference()));
      case DECLINED -> events.publishEvent(new PaymentDeclined(payment.getReference()));
      case REFUNDING -> events.publishEvent(new RefundRequested(paymentId));
      default -> throw new IllegalStateException("Unexpected state " + payment.getState());
    }
  }

  public void refunded(UUID paymentId) {
    repository.findById(paymentId).orElseThrow().refunded();
  }

}
