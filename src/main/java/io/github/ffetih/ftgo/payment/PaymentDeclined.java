package io.github.ffetih.ftgo.payment;

/** The provider has said no, for example because the card has no money. The reference is the one from the request. */
public record PaymentDeclined(long reference) {
}
