package io.github.ffetih.ftgo.payment;

import java.time.Instant;

/** The provider does not give the money back, because the bank already argues about it. A person has to look. */
public record PaymentRefundRefused(long reference, Instant at) {
}
