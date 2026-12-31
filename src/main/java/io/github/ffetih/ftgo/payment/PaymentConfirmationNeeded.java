package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** The consumer has to open this page of his bank. The reference is the one from the request. */
public record PaymentConfirmationNeeded(long reference, String url, Instant at) {
}
