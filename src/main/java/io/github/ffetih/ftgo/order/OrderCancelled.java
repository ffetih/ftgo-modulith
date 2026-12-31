package io.github.ffetih.ftgo.order;

import java.time.Instant;

/** Nobody wants this order any more. Money that is already paid goes back. */
public record OrderCancelled(long orderId, Instant at) {
}
