package io.github.ffetih.ftgo.restaurant;

import org.springframework.stereotype.Service;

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

  /** Is this the user who runs the restaurant? */
  public boolean isManager(long restaurantId, String userId) {
    return repository.findById(restaurantId).filter(restaurant -> restaurant.isManagedBy(userId)).isPresent();
  }

}
