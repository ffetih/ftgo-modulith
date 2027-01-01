package io.github.ffetih.ftgo.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Asks the provider. This is not an {@code @ApplicationModuleListener}, because that one opens a transaction: a slow
 * provider would then keep a connection of the database busy for every payment. If a call fails, the event comes again.
 */
@Component
class ProviderCalls {

  private static final Logger LOG = LoggerFactory.getLogger(ProviderCalls.class);

  private static final int ATTEMPTS = 3;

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
    if (!payment.getState().isOpen()) {
      // somebody else was faster, or the same event comes again
      return;
    }
    var answer = ask(payment);
    write(() -> results.charged(payment.getId(), answer));
  }

  @Async
  @TransactionalEventListener
  void on(RefundRequested event) {
    var payment = repository.findById(event.paymentId()).orElseThrow();
    if (payment.getState() != PaymentState.REFUNDING) {
      // the same event comes again
      return;
    }
    try {
      provider.refund(payment.getChargeId());
      write(() -> results.refunded(payment.getId()));
    } catch (PaymentRefusedException e) {
      LOG.error("Somebody has to look at payment {}, the provider does not give the money back: {}",
          payment.getId(), e.getMessage());
      write(() -> results.refundRefused(payment.getId()));
    }
  }

  /**
   * The webhook and the consumer who comes back from his bank often tell us the same in the same moment. Then two of us
   * have the same answer, and only one can write it. The other one looks again, and normally has nothing left to do.
   */
  private static void write(Runnable result) {
    for (int attempt = 1; ; attempt++) {
      try {
        result.run();
        return;
      } catch (OptimisticLockingFailureException e) {
        if (attempt == ATTEMPTS) {
          throw e;
        }
        LOG.info("Somebody else has just changed the same payment, so we look again");
      }
    }
  }

  private ChargeResult ask(Payment payment) {
    try {
      var now = payment.getChargeId() == null
          ? results.opened(payment.getId(), provider.open(payment.getId().toString(), payment.getAmount()))
          : payment;
      // also when it is cancelled: an earlier call can have taken the money, only the provider knows
      return now.getState().isClosing()
          ? provider.close(now.getChargeId())
          : provider.charge(now.getChargeId(), now.getCardToken());
    } catch (PaymentRefusedException e) {
      LOG.warn("The provider does not take payment {}: {}", payment.getId(), e.getMessage());
      return ChargeResult.NOT_PAID;
    }
  }

}
