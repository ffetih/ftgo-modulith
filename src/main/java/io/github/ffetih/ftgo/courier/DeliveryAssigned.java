package io.github.ffetih.ftgo.courier;

import java.time.Instant;

/** A courier will bring this order. */
public record DeliveryAssigned(long orderId, long courierId, String courierFirstName, Instant at) {
}
