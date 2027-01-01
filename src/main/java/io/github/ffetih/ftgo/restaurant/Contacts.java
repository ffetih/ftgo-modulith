package io.github.ffetih.ftgo.restaurant;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Where a restaurant gets its mails. An address counts only after somebody has read a code there. */
@Service
class Contacts {

  /** For all restaurants of one user. Each new restaurant could send a code to somebody else. */
  static final int RESTAURANTS_IN_AN_HOUR = 20;

  private final RestaurantRepository repository;

  private final ApplicationEventPublisher events;

  private final SecureRandom random = new SecureRandom();

  Contacts(RestaurantRepository repository, ApplicationEventPublisher events) {
    this.repository = repository;
    this.events = events;
  }

  @Transactional(readOnly = true)
  Contact get(long id, String userId) {
    return Contact.of(mine(id, userId));
  }

  /** The same address again means: send me a new code. */
  @Transactional
  Contact change(long id, String userId, String email) {
    var restaurant = mine(id, userId);
    if (email == null) {
      restaurant.forgetContact();
    } else if (!restaurant.hasConfirmed(email)) {
      var now = Instant.now();
      if (restaurant.hasJustGotACode(now)) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
            "We have just sent a code. Try again in a minute");
      }
      if (repository.countByManagerIdAndContactCodeAtAfter(userId, now.minus(Duration.ofHours(1)))
          >= RESTAURANTS_IN_AN_HOUR) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
            "We have sent you too many codes. Try again in an hour");
      }
      var codeId = UUID.randomUUID();
      restaurant.newContact(email, codeId, "%08d".formatted(random.nextInt(100_000_000)), now);
      events.publishEvent(new ContactConfirmationNeeded(codeId, id));
    }
    return Contact.of(restaurant);
  }

  /** Throws nothing when the code is wrong, or the number of attempts would not be saved. */
  @Transactional
  Attempt confirm(long id, String userId, String code) {
    return mine(id, userId).confirmContact(code, Instant.now());
  }

  private Restaurant mine(long id, String userId) {
    return repository.findById(id)
        .filter(it -> it.isManagedBy(userId))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  enum Attempt {

    CONFIRMED, WRONG,

    /** There is no code, it is too old, or somebody has guessed too often. */
    CLOSED

  }

  record Contact(String email, boolean confirmed) {

    private static Contact of(Restaurant restaurant) {
      return new Contact(restaurant.getContactEmail(), restaurant.isContactConfirmed());
    }

  }

}
