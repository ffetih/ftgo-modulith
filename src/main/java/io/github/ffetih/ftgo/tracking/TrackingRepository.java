package io.github.ffetih.ftgo.tracking;

import io.github.ffetih.ftgo.tracking.Tracking.Entry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;

@Repository
class TrackingRepository {

  private final JdbcClient jdbc;

  TrackingRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Returns false when we know this step already, because the same event can come twice. */
  boolean add(long orderId, Step step, String detail, Instant at) {
    return jdbc.sql("""
            insert into tracking.steps (order_id, step, detail, happened_at)
            values (:orderId, :step, :detail, :at)
            on conflict do nothing""")
        .param("orderId", orderId)
        .param("step", step.name())
        .param("detail", detail)
        .param("at", at.atOffset(ZoneOffset.UTC))
        .update() > 0;
  }

  /** In the order in which it happened. The events can come to us in another order. */
  Tracking find(long orderId) {
    var steps = jdbc.sql("""
            select step, detail, happened_at from tracking.steps
            where order_id = :orderId
            order by happened_at""")
        .param("orderId", orderId)
        .query((row, number) -> new Entry(
            Step.valueOf(row.getString("step")),
            row.getString("detail"),
            row.getTimestamp("happened_at").toInstant()))
        .list();
    return Tracking.of(orderId, steps);
  }

}
