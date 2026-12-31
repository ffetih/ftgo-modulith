package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** The money is on its way back. The reference is the one from the request. */
public record PaymentRefunded(long reference, Instant at) {
}
