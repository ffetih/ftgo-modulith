package io.github.ffetih.ftgo.report;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Says when a statement is ready. It does not know who sends it, or if anybody does.
 *
 * <p>It looks every hour and not only once a month. So it does not matter if the application was down on the first day,
 * and with two applications the table decides which one was faster.
 */
@Component
@Transactional
class StatementAnnouncer {

  /** An order from the last evening of the month can still be cancelled in the night. */
  private static final Duration QUIET = Duration.ofHours(12);

  private final ReportRepository repository;

  private final ApplicationEventPublisher events;

  private final ZoneId zone;

  StatementAnnouncer(ReportRepository repository, ApplicationEventPublisher events,
      @Value("${ftgo.time-zone}") ZoneId zone) {
    this.repository = repository;
    this.events = events;
    this.zone = zone;
  }

  @Scheduled(cron = "0 7 * * * *")
  public void check() {
    announceLastMonth(Instant.now());
  }

  public void announceLastMonth(Instant now) {
    var month = YearMonth.from(now.minus(QUIET).atZone(zone)).minusMonths(1);
    var from = Statements.start(month, zone);
    var to = Statements.start(month.plusMonths(1), zone);
    repository.newStatements(month.atDay(1), from, to, now)
        .forEach(restaurantId -> announce(restaurantId, month, zone));
  }

  /** Also when it was already announced: somebody wants it again. */
  public void announce(long restaurantId, YearMonth month, ZoneId zone) {
    events.publishEvent(new StatementReady(UUID.randomUUID(), restaurantId, month, zone.getId()));
  }

}
