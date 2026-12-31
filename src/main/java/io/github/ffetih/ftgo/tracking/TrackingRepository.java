package io.github.ffetih.ftgo.tracking;

import io.github.ffetih.ftgo.tracking.Tracking.Entry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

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

  Tracking find(long orderId) {
    return findAll(List.of(orderId)).getFirst();
  }

  /** The newest order first, and the steps in the order in which they happened. The events can come in another one. */
  List<Tracking> findAll(Collection<Long> orderIds) {
    if (orderIds.isEmpty()) {
      return List.of();
    }
    var steps = new TreeMap<Long, List<Entry>>(Comparator.reverseOrder());
    orderIds.forEach(orderId -> steps.put(orderId, new ArrayList<>()));
    jdbc.sql("""
            select order_id, step, detail, happened_at from tracking.steps
            where order_id in (:orderIds)
            order by happened_at""")
        .param("orderIds", orderIds)
        .query(row -> {
          steps.get(row.getLong("order_id")).add(new Entry(
              Step.valueOf(row.getString("step")),
              row.getString("detail"),
              row.getTimestamp("happened_at").toInstant()));
        });
    return steps.entrySet().stream().map(it -> Tracking.of(it.getKey(), it.getValue())).toList();
  }

}
