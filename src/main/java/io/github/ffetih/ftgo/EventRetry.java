package io.github.ffetih.ftgo;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Sends an event again when its listener has failed. Without this it would only stay in the table.
 *
 * <p>All running applications do this, but only one at a time. Two of them could find the same event, and send the same
 * mail twice.
 */
@Component
@EnableScheduling
class EventRetry {

  /** Any number, but another one than in the rest of the code. */
  private static final int LOCK = 71;

  /** An event without a result after this time counts as failed, for example because the application was stopped. */
  private static final Duration LONGEST_WORK = Duration.ofMinutes(1);

  /** Many, so that some events that never work do not keep the others waiting. */
  private static final int AT_ONCE = 1000;

  private final EventPublicationRegistry allEvents;

  private final FailedEventPublications failedEvents;

  private final JdbcTemplate jdbc;

  EventRetry(EventPublicationRegistry allEvents, FailedEventPublications failedEvents, JdbcTemplate jdbc) {
    this.allEvents = allEvents;
    this.failedEvents = failedEvents;
    this.jdbc = jdbc;
  }

  @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT30S")
  void retry() {
    // the lock has its own connection, and no transaction: the listeners start at once and need to see what we write
    jdbc.execute((ConnectionCallback<Void>) connection -> {
      try (var statement = connection.createStatement()) {
        var lock = statement.executeQuery("select pg_try_advisory_lock(" + LOCK + ")");
        lock.next();
        if (lock.getBoolean(1)) {
          try {
            // Spring Modulith can do this by itself, but then all applications do it, and without our lock
            allEvents.markStalePublicationsFailed(status -> LONGEST_WORK);
            failedEvents.resubmit(
                ResubmissionOptions.defaults().withMinAge(Duration.ofSeconds(10)).withBatchSize(AT_ONCE));
          } finally {
            statement.execute("select pg_advisory_unlock(" + LOCK + ")");
          }
        }
      }
      return null;
    });
  }

}
