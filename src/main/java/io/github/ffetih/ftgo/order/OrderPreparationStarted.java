package io.github.ffetih.ftgo.order;

import java.time.Instant;

/** The kitchen has started. */
public record OrderPreparationStarted(long orderId, Instant at) {
}
