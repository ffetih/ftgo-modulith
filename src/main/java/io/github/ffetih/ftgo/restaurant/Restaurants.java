package io.github.ffetih.ftgo.restaurant;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** What the other modules may ask about restaurants. */
@Service
public class Restaurants {

  private final RestaurantRepository repository;

  Restaurants(RestaurantRepository repository) {
    this.repository = repository;
  }

  /**
   * @throws RestaurantNotFoundException if there is no such restaurant
   */
  public RestaurantDetails get(long restaurantId) {
    return repository.findById(restaurantId)
        .orElseThrow(() -> new RestaurantNotFoundException(restaurantId))
        .toDetails();
  }

  /** The mail address, if it is confirmed. It is not in the details, because those are for everybody. */
  public Optional<String> contactOf(long restaurantId) {
    return repository.findById(restaurantId).filter(Restaurant::isContactConfirmed).map(Restaurant::getContactEmail);
  }

  /** The code that has to go to a new address, if it still waits for it. */
  public Optional<ContactCode> contactCode(long restaurantId, UUID codeId) {
    return repository.findById(restaurantId).map(restaurant -> restaurant.openCode(codeId, Instant.now()));
  }

  /** The restaurants that this user runs. */
  public Set<Long> idsOf(String userId) {
    return repository.findByManagerIdOrderById(userId).stream().map(Restaurant::getId).collect(Collectors.toSet());
  }

  /** Is this the user who runs the restaurant? */
  public boolean isManager(long restaurantId, String userId) {
    return repository.findById(restaurantId).filter(restaurant -> restaurant.isManagedBy(userId)).isPresent();
  }

}
