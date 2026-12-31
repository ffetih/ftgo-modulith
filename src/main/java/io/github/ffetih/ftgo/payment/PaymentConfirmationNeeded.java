package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/**
 * The consumer has to go to a page of his bank. The address is not here, because everybody can hear this. Only who pays
 * gets it, from {@code GET /payments/{reference}}. The reference is the one from the request.
 */
public record PaymentConfirmationNeeded(long reference, Instant at) {
}
