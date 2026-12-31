package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** The money is there. The reference is the one from the request. */
public record PaymentReceived(long reference, Instant at) {
}
