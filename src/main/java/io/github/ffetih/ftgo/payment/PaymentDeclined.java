package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** We get no money for this. The reference is the one from the request. */
public record PaymentDeclined(long reference, Instant at) {
}
