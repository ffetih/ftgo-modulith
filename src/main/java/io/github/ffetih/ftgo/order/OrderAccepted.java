package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Address;

import java.time.Instant;

/** The restaurant has taken the order. It holds all that a listener needs, so nobody has to ask back. */
public record OrderAccepted(
    long orderId,
    String restaurantName,
    Address restaurantAddress,
    Address deliveryAddress,
    Instant readyBy,
    Instant at) {
}
