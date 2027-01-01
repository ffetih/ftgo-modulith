package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Money;

import java.time.Instant;

/** The consumer has ordered, and we have saved it. It is not paid yet. */
public record OrderReceived(long orderId, long restaurantId, String restaurantName, Money total, Instant at) {
}
