package io.github.ffetih.ftgo.courier;

import java.time.Instant;

/** The consumer has the order. */
public record DeliveryArrived(long orderId, Instant at) {
}
