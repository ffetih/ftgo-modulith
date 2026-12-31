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
    var chargeId = payment.getChargeId();
    if (chargeId == null) {
      chargeId = results.opened(payment.getId(), provider.open(payment.getId().toString(), payment.getAmount()));
    }
    // also when it is cancelled: an earlier call can have taken the money, only the provider knows
    var result = payment.getState().isClosing()
        ? provider.close(chargeId)
        : provider.charge(chargeId, payment.getCardToken());
    results.charged(payment.getId(), result);
  }

  @Async
  @TransactionalEventListener
  void on(RefundRequested event) {
    var payment = repository.findById(event.paymentId()).orElseThrow();
    provider.refund(payment.getChargeId());
    results.refunded(payment.getId());
  }

}
