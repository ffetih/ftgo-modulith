package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.report.OpenOrder.Times;
import io.github.ffetih.ftgo.shared.Money;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/** Every event can come twice and too early, so each one only fills its own columns. */
@Repository
class ReportRepository {

  /** The same for every table: what we have and may keep, and how long it took. */
  private static final String NUMBERS = """
      count(o.order_id) as orders, count(o.delivered_at) as delivered, count(o.cancelled_at) as cancelled,
      count(o.declined_at) as declined,
      coalesce(sum(o.total) filter (where o.paid_at is not null and o.cancelled_at is null), 0) as revenue,
      round(avg(extract(epoch from o.delivered_at - o.received_at)) / 60) as minutes""";

  private final JdbcClient jdbc;

  ReportRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  void received(long orderId, long restaurantId, String restaurantName, Money total, Instant at) {
    jdbc.sql("""
            insert into reports.orders (order_id, restaurant_id, restaurant_name, total, received_at)
            values (:orderId, :restaurantId, :restaurantName, :total, :at)
            on conflict (order_id) do update set restaurant_id = excluded.restaurant_id,
              restaurant_name = excluded.restaurant_name, total = excluded.total, received_at = excluded.received_at""")
        .param("orderId", orderId)
        .param("restaurantId", restaurantId)
        .param("restaurantName", restaurantName)
        .param("total", total.amount())
        .param("at", utc(at))
        .update();
  }

  void accepted(long orderId, Instant readyBy, Instant at) {
    jdbc.sql("""
            insert into reports.orders (order_id, ready_by, accepted_at) values (:orderId, :readyBy, :at)
            on conflict (order_id) do update set ready_by = excluded.ready_by, accepted_at = excluded.accepted_at""")
        .param("orderId", orderId)
        .param("readyBy", utc(readyBy))
        .param("at", utc(at))
        .update();
  }

  void courierFound(long orderId, long courierId, String name, Instant at) {
    jdbc.sql("""
            insert into reports.orders (order_id, courier_id, courier_name, courier_found_at)
            values (:orderId, :courierId, :name, :at)
            on conflict (order_id) do update set courier_id = excluded.courier_id,
              courier_name = excluded.courier_name, courier_found_at = excluded.courier_found_at""")
        .param("orderId", orderId)
        .param("courierId", courierId)
        .param("name", name)
        .param("at", utc(at))
        .update();
  }

  void happened(long orderId, Moment moment, Instant at) {
    jdbc.sql("""
            insert into reports.orders (order_id, %1$s) values (:orderId, :at)
            on conflict (order_id) do update set %1$s = excluded.%1$s""".formatted(moment.column()))
        .param("orderId", orderId)
        .param("at", utc(at))
        .update();
  }

  /** Also the days without an order, the newest first. An order belongs to the day on which it came. */
  List<Day> days(LocalDate first, LocalDate last, ZoneId zone) {
    return jdbc.sql("""
            select d.day, %s
            from generate_series(cast(:first as timestamp), cast(:last as timestamp), interval '1 day') as d (day)
            left join reports.orders o on o.received_at >= d.day at time zone :zone
              and o.received_at < (d.day + interval '1 day') at time zone :zone
            group by d.day
            order by d.day desc""".formatted(NUMBERS))
        .param("first", first)
        .param("last", last)
        .param("zone", zone.getId())
        .query((row, number) -> new Day(row.getObject("day", LocalDateTime.class).toLocalDate(), numbers(row)))
        .list();
  }

  /** The one with the most money first. */
  List<RestaurantNumbers> restaurants(Instant from) {
    return jdbc.sql("""
            select o.restaurant_id, max(o.restaurant_name) as name, %s
            from reports.orders o
            where o.received_at >= :from
            group by o.restaurant_id
            order by revenue desc, o.restaurant_id
            limit 100""".formatted(NUMBERS))
        .param("from", utc(from))
        .query((row, number) ->
            new RestaurantNumbers(row.getLong("restaurant_id"), row.getString("name"), numbers(row)))
        .list();
  }

  /** Who has brought the most first. */
  List<CourierNumbers> couriers(Instant from) {
    return jdbc.sql("""
            select courier_id, max(courier_name) as name, count(*) as delivered,
              round(avg(extract(epoch from picked_up_at - ready_at)) / 60) as food_waited,
              round(avg(extract(epoch from delivered_at - picked_up_at)) / 60) as on_the_way
            from reports.orders
            where received_at >= :from and delivered_at is not null and courier_id is not null
            group by courier_id
            order by delivered desc, courier_id
            limit 100""")
        .param("from", utc(from))
        .query((row, number) -> new CourierNumbers(row.getLong("courier_id"), row.getString("name"),
            row.getLong("delivered"), row.getBigDecimal("food_waited"), row.getBigDecimal("on_the_way")))
        .list();
  }

  /** What a restaurant has earned between two times, the oldest order first. */
  Statement statement(long restaurantId, Instant from, Instant to) {
    var lines = jdbc.sql("""
            select order_id, received_at, total from reports.orders
            where restaurant_id = :restaurantId and received_at >= :from and received_at < :to
              and paid_at is not null and cancelled_at is null
            order by received_at, order_id""")
        .param("restaurantId", restaurantId)
        .param("from", utc(from))
        .param("to", utc(to))
        .query((row, number) ->
            new Line(row.getLong("order_id"), instant(row, "received_at"), row.getBigDecimal("total")))
        .list();
    var cancelled = jdbc.sql("""
            select count(*) from reports.orders
            where restaurant_id = :restaurantId and received_at >= :from and received_at < :to
              and cancelled_at is not null""")
        .param("restaurantId", restaurantId)
        .param("from", utc(from))
        .param("to", utc(to))
        .query(Long.class)
        .single();
    return new Statement(lines, cancelled);
  }

  /** The restaurants with money in this month that were not announced before. Each one is here only once, ever. */
  List<Long> newStatements(LocalDate month, Instant from, Instant to, Instant now) {
    return jdbc.sql("""
            insert into reports.statements (restaurant_id, month, announced_at)
            select distinct restaurant_id, cast(:month as date), cast(:now as timestamptz) from reports.orders
            where received_at >= :from and received_at < :to and paid_at is not null and cancelled_at is null
            on conflict do nothing
            returning restaurant_id""")
        .param("month", month)
        .param("now", utc(now))
        .param("from", utc(from))
        .param("to", utc(to))
        .query(Long.class)
        .list();
  }

  /** The oldest first. */
  List<OpenOrder> open(Instant now) {
    return jdbc.sql("""
            select * from reports.orders
            where received_at is not null and delivered_at is null and cancelled_at is null and declined_at is null
            order by received_at
            limit 200""")
        .query((row, number) -> OpenOrder.of(row.getLong("order_id"), row.getString("restaurant_name"),
            row.getBigDecimal("total"),
            new Times(instant(row, "received_at"), instant(row, "paid_at"), instant(row, "accepted_at"),
                instant(row, "ready_by"), instant(row, "ready_at"), instant(row, "courier_found_at"),
                instant(row, "picked_up_at")),
            now))
        .list();
  }

  List<RefusedRefund> refusedRefunds() {
    return jdbc.sql("""
            select order_id, restaurant_name, total, refund_refused_at from reports.orders
            where refund_refused_at is not null and refund_done_at is null
            order by refund_refused_at""")
        .query((row, number) -> new RefusedRefund(row.getLong("order_id"), row.getString("restaurant_name"),
            row.getBigDecimal("total"), instant(row, "refund_refused_at")))
        .list();
  }

  /** Returns false when there is nothing to do for this order. */
  boolean refundDone(long orderId, String userId, Instant at) {
    return jdbc.sql("""
            update reports.orders set refund_done_at = :at, refund_done_by = :userId
            where order_id = :orderId and refund_refused_at is not null and refund_done_at is null""")
        .param("orderId", orderId)
        .param("userId", userId)
        .param("at", utc(at))
        .update() > 0;
  }

  /** The table of Spring Modulith belongs to no module. What is done is not in it any more. */
  List<StuckEvent> eventsOlderThan(Instant time) {
    return jdbc.sql("""
            select event_type, listener_id, publication_date, coalesce(completion_attempts, 0) as attempts
            from events.event_publication
            where completion_date is null and publication_date < :time
            order by publication_date
            limit 100""")
        .param("time", utc(time))
        .query((row, number) -> new StuckEvent(StuckEvent.lastName(row.getString("event_type")),
            StuckEvent.listener(row.getString("listener_id")), instant(row, "publication_date"),
            row.getInt("attempts")))
        .list();
  }

  private static Numbers numbers(ResultSet row) throws SQLException {
    return new Numbers(row.getLong("orders"), row.getLong("delivered"), row.getLong("cancelled"),
        row.getLong("declined"), row.getBigDecimal("revenue"), row.getObject("minutes", BigDecimal.class));
  }

  private static OffsetDateTime utc(Instant time) {
    return time.atOffset(ZoneOffset.UTC);
  }

  private static Instant instant(ResultSet row, String column) throws SQLException {
    var time = row.getTimestamp(column);
    return time == null ? null : time.toInstant();
  }

  /**
   * @param revenue        paid and not cancelled
   * @param averageMinutes from the order to the door, null without a delivery
   */
  record Numbers(long orders, long delivered, long cancelled, long declined, BigDecimal revenue,
      BigDecimal averageMinutes) {
  }

  record Day(LocalDate day, Numbers numbers) {
  }

  record RestaurantNumbers(long restaurantId, String name, Numbers numbers) {
  }

  /**
   * @param foodWaitedMinutes from "the food is ready" to "I have it", on average
   * @param onTheWayMinutes   from there to the door
   */
  record CourierNumbers(long courierId, String name, long delivered, BigDecimal foodWaitedMinutes,
      BigDecimal onTheWayMinutes) {
  }

  /** Only orders that are paid and not cancelled, the same as in "revenue". */
  record Statement(List<Line> lines, long cancelled) {
  }

  record Line(long orderId, Instant at, BigDecimal total) {
  }

  record RefusedRefund(long orderId, String restaurantName, BigDecimal total, Instant refusedAt) {
  }

  /** Without the content of the event, because it can say something about a person. */
  record StuckEvent(String event, String listener, Instant since, int attempts) {

    /** From "a.b.OrderReceived" to "OrderReceived". */
    static String lastName(String name) {
      return name.substring(name.lastIndexOf('.') + 1);
    }

    /** From "a.b.TrackingListener.on(a.b.OrderReceived)" to "TrackingListener". */
    static String listener(String id) {
      var method = id.contains("(") ? id.substring(0, id.indexOf('(')) : id;
      return method.contains(".") ? lastName(method.substring(0, method.lastIndexOf('.'))) : method;
    }

  }

}
