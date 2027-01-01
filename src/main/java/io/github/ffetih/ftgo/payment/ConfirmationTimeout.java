package io.github.ffetih.ftgo.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Ends the payments that nobody confirms. It also finds a paid one when we have never heard about it. */
@Component
class ConfirmationTimeout {

  private static final Logger LOG = LoggerFactory.getLogger(ConfirmationTimeout.class);

  private final PaymentResults results;

  ConfirmationTimeout(PaymentResults results) {
    this.results = results;
  }

  @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
  void check() {
    try {
      results.expire(Instant.now());
    } catch (OptimisticLockingFailureException e) {
      // the same minute in another running application, or the answer has just come
      LOG.info("Somebody else has just changed a payment: {}", e.getMessage());
    }
  }

}
