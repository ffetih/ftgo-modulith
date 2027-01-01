package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the other modules may ask about payments. Both methods only write down what has to be done, in the transaction
 * of the caller. The provider is asked after that transaction.
 */
@Service
@Transactional
public class Payments {

  private final PaymentRepository repository;

  private final ApplicationEventPublisher events;

  Payments(PaymentRepository repository, ApplicationEventPublisher events) {
    this.repository = repository;
    this.events = events;
  }

  /**
   * The answer comes later, as {@link PaymentReceived} or {@link PaymentDeclined}.
   *
   * @param reference what the payment is for, the caller chooses it, and it can be used only once
   * @param cardToken stands for the card, the provider gives it to the browser, we never see the number of the card
   * @param payerId the user who pays, only he can see this payment
   */
  public void request(long reference, Money amount, String cardToken, String payerId) {
    var payment = repository.save(new Payment(reference, amount, cardToken, payerId));
    events.publishEvent(ChargeRequested.of(payment));
  }

  /**
   * Gives the money back, also when it is still on its way to us.
   *
   * @return false if there is nothing to cancel, because the payment was declined
   */
  public boolean cancel(long reference) {
    var payment = repository.findByReference(reference)
        .orElseThrow(() -> new IllegalArgumentException("There is no payment for " + reference));
    var before = payment.getState();
    payment.cancel();
    if (before == PaymentState.PAID) {
      events.publishEvent(new RefundRequested(payment.getId()));
    } else if (before == PaymentState.NEEDS_CONFIRMATION) {
      // close it at the provider, or the consumer could still confirm it
      events.publishEvent(ChargeRequested.of(payment));
    }
    return before != PaymentState.DECLINED;
  }

}
