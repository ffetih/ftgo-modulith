package io.github.ffetih.ftgo.order;

import java.time.Instant;

/** The consumer has ordered, and we have saved it. It is not paid yet. */
public record OrderReceived(long orderId, String restaurantName, Instant at) {
}
