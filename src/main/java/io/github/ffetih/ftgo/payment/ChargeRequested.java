package io.github.ffetih.ftgo.payment;

import java.util.UUID;

/**
 * Asks the provider about a payment, and lets it go on as far as possible. This can happen more than once for one
 * payment. Then every event needs its own id, because Spring Modulith finds an event again by its content.
 */
record ChargeRequested(UUID paymentId, UUID eventId) {

  static ChargeRequested of(Payment payment) {
    return new ChargeRequested(payment.getId(), UUID.randomUUID());
  }

}
