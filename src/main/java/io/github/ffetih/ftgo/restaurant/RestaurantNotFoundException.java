package io.github.ffetih.ftgo.restaurant;

public class RestaurantNotFoundException extends RuntimeException {

  RestaurantNotFoundException(long restaurantId) {
    super("There is no restaurant " + restaurantId);
  }

}
