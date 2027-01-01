package io.github.ffetih.ftgo.notification;

import io.github.ffetih.ftgo.notification.StatementMail.State;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
class StatementMailRepository {

  private static final RowMapper<StatementMail> MAIL = (row, number) -> {
    var sentAt = row.getTimestamp("sent_at");
    return new StatementMail(row.getObject("id", UUID.class), row.getLong("restaurant_id"),
        row.getString("restaurant_name"), YearMonth.from(row.getObject("month", LocalDate.class)),
        row.getString("zone"), row.getString("recipient"), State.valueOf(row.getString("state")),
        row.getTimestamp("created_at").toInstant(), sentAt == null ? null : sentAt.toInstant(),
        row.getString("problem"));
  };

  private final JdbcClient jdbc;

  StatementMailRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Returns false when we have it already, because the same event can come twice. */
  boolean add(StatementMail mail) {
    return jdbc.sql("""
            insert into notifications.statement_mails
              (id, restaurant_id, restaurant_name, month, zone, recipient, state, created_at)
            values (:id, :restaurantId, :restaurantName, :month, :zone, :recipient, :state, :createdAt)
            on conflict do nothing""")
        .param("id", mail.id())
        .param("restaurantId", mail.restaurantId())
        .param("restaurantName", mail.restaurantName())
        .param("month", mail.month().atDay(1))
        .param("zone", mail.zone())
        .param("recipient", mail.recipient())
        .param("state", mail.state().name())
        .param("createdAt", mail.createdAt().atOffset(ZoneOffset.UTC))
        .update() > 0;
  }

  StatementMail get(UUID id) {
    return jdbc.sql("select * from notifications.statement_mails where id = :id").param("id", id).query(MAIL).single();
  }

  void sent(UUID id, Instant at) {
    jdbc.sql("update notifications.statement_mails set state = 'SENT', sent_at = :at where id = :id")
        .param("id", id)
        .param("at", at.atOffset(ZoneOffset.UTC))
        .update();
  }

  void refused(UUID id, String problem) {
    jdbc.sql("update notifications.statement_mails set state = 'REFUSED', problem = :problem where id = :id")
        .param("id", id)
        .param("problem", problem)
        .update();
  }

  List<StatementMail> newest() {
    return jdbc.sql("select * from notifications.statement_mails order by created_at desc limit 50").query(MAIL).list();
  }

}
