package io.github.ffetih.ftgo;

import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Sends an event again when its listener has failed. Without this it would only stay in the table. */
@Component
@EnableScheduling
class EventRetry {

  private final FailedEventPublications failedEvents;

  EventRetry(FailedEventPublications failedEvents) {
    this.failedEvents = failedEvents;
  }

  @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT30S")
  void retry() {
    failedEvents.resubmit(ResubmissionOptions.defaults().withMinAge(Duration.ofSeconds(10)));
  }

}
