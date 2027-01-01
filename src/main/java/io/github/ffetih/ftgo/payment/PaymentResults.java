package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.payment.ChargeResult.Outcome;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Writes down what the provider has answered, and tells the others. */
@Service
@Transactional
class PaymentResults {

  /** So long can the consumer look for his phone. */
  static final Duration TIME_TO_CONFIRM = Duration.ofMinutes(15);

  private final PaymentRepository repository;

  private final ApplicationEventPublisher events;

  PaymentResults(PaymentRepository repository, ApplicationEventPublisher events) {
    this.repository = repository;
    this.events = events;
  }

  /** Returns the payment as it is now: the id that counts, and maybe somebody has cancelled it in the meantime. */
  public Payment opened(UUID paymentId, String chargeId) {
    var payment = repository.findById(paymentId).orElseThrow();
    payment.opened(chargeId);
    return payment;
  }

  public void charged(UUID paymentId, ChargeResult result) {
    var payment = repository.findById(paymentId).orElseThrow();
    if (payment.getState().isClosing() && result.outcome() == Outcome.NEEDS_CONFIRMATION) {
      // this answer is older than our wish to close it, so ask again, and now for closing
      events.publishEvent(ChargeRequested.of(payment));
      return;
    }
    var before = payment.getState();
    payment.charged(result, Instant.now().plus(TIME_TO_CONFIRM));
    if (before == payment.getState()) {
      return;
    }
    switch (payment.getState()) {
      case PAID -> events.publishEvent(new PaymentReceived(payment.getReference(), Instant.now()));
      case DECLINED -> events.publishEvent(new PaymentDeclined(payment.getReference(), Instant.now()));
      case REFUNDING -> events.publishEvent(new RefundRequested(paymentId));
      case NEEDS_CONFIRMATION -> events.publishEvent(
          new PaymentConfirmationNeeded(payment.getReference(), Instant.now()));
      case CANCELLED -> events.publishEvent(new PaymentCancelled(payment.getReference(), Instant.now()));
      default -> throw new IllegalStateException("Unexpected state " + payment.getState());
    }
  }

  public void refunded(UUID paymentId) {
    var payment = repository.findById(paymentId).orElseThrow();
    if (payment.getState() == PaymentState.REFUNDING) {
      payment.refunded();
      events.publishEvent(new PaymentRefunded(payment.getReference(), Instant.now()));
    }
  }

  public void refundRefused(UUID paymentId) {
    var payment = repository.findById(paymentId).orElseThrow();
    if (payment.getState() == PaymentState.REFUNDING) {
      payment.refundRefused();
      events.publishEvent(new PaymentRefundRefused(payment.getReference(), Instant.now()));
    }
  }

  /** Something has happened at the bank. We do not believe what we hear, we ask the provider. */
  public void askAgain(String chargeId) {
    repository.findByChargeId(chargeId)
        .filter(payment -> payment.getState() == PaymentState.NEEDS_CONFIRMATION)
        .ifPresent(payment -> events.publishEvent(ChargeRequested.of(payment)));
  }

  public void expire(Instant now) {
    for (var payment : repository.findByStateAndConfirmByBefore(PaymentState.NEEDS_CONFIRMATION, now)) {
      payment.expire();
      events.publishEvent(ChargeRequested.of(payment));
    }
  }

}
