package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** Closed before any money moved. The reference is the one from the request. */
public record PaymentCancelled(long reference, Instant at) {
}
