package io.github.ffetih.ftgo.courier;

import java.time.Instant;

/** A courier will bring this order. */
public record DeliveryAssigned(long orderId, String courierFirstName, Instant at) {
}
