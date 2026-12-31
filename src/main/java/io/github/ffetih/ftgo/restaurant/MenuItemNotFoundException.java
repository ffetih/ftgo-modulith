package io.github.ffetih.ftgo.restaurant;

public class MenuItemNotFoundException extends RuntimeException {

  MenuItemNotFoundException(long restaurantId, String itemId) {
    super("Restaurant " + restaurantId + " has no item " + itemId + " on its menu");
  }

}
