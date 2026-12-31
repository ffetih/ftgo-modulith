package io.github.ffetih.ftgo.order;

import java.time.Instant;

/** The kitchen is done, the courier can take it. */
public record OrderReady(long orderId, Instant at) {
}
