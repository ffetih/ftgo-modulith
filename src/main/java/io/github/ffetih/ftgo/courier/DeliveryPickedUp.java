package io.github.ffetih.ftgo.courier;

import java.time.Instant;

/** The courier has left the restaurant with the order. */
public record DeliveryPickedUp(long orderId, Instant at) {
}
