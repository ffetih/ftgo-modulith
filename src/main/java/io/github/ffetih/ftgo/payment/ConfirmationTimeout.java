package io.github.ffetih.ftgo.payment;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Ends the payments that nobody confirms. It also finds a paid one when we have never heard about it. */
@Component
class ConfirmationTimeout {

  private final PaymentResults results;

  ConfirmationTimeout(PaymentResults results) {
    this.results = results;
  }

  @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
  void check() {
    results.expire(Instant.now());
  }

}
