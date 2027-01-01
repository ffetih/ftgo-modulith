package io.github.ffetih.ftgo.notification;

import io.github.ffetih.ftgo.notification.StatementMail.State;
import io.github.ffetih.ftgo.report.StatementReady;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Saves the mail and the wish to send it together. So neither of them can get lost. */
@Component
class StatementListener {

  private final StatementMailRepository repository;

  private final Restaurants restaurants;

  private final ApplicationEventPublisher events;

  StatementListener(StatementMailRepository repository, Restaurants restaurants, ApplicationEventPublisher events) {
    this.repository = repository;
    this.restaurants = restaurants;
    this.events = events;
  }

  @ApplicationModuleListener
  void on(StatementReady event) {
    var recipient = restaurants.contactOf(event.restaurantId()).orElse(null);
    var mail = new StatementMail(event.id(), event.restaurantId(), restaurants.get(event.restaurantId()).name(),
        event.month(), event.zone(), recipient, recipient == null ? State.NO_ADDRESS : State.WAITING, Instant.now(),
        null, null);
    if (repository.add(mail) && mail.state() == State.WAITING) {
      events.publishEvent(new SendRequested(mail.id()));
    }
  }

}
