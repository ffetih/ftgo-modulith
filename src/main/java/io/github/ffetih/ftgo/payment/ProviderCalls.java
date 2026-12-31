package io.github.ffetih.ftgo.payment;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Asks the provider. This is not an {@code @ApplicationModuleListener}, because that one opens a transaction: a slow
 * provider would then keep a connection of the database busy for every payment. If a call fails, the event comes again.
 */
@Component
class ProviderCalls {

  private final PaymentRepository repository;

  private final PaymentProvider provider;

  private final PaymentResults results;

  ProviderCalls(PaymentRepository repository, PaymentProvider provider, PaymentResults results) {
    this.repository = repository;
    this.provider = provider;
    this.results = results;
  }

  @Async
  @TransactionalEventListener
  void on(ChargeRequested event) {
    var payment = repository.findById(event.paymentId()).orElseThrow();
    // also when it is cancelled: an earlier call can have taken the money, only this answer tells us
    var charge = provider.charge("charge-" + payment.getId(), payment.getCardToken(), payment.getAmount());
    results.charged(payment.getId(), charge);
  }

  @Async
  @TransactionalEventListener
  void on(RefundRequested event) {
    var payment = repository.findById(event.paymentId()).orElseThrow();
    provider.refund("refund-" + payment.getId(), payment.getChargeId(), payment.getAmount());
    results.refunded(payment.getId());
  }

}
