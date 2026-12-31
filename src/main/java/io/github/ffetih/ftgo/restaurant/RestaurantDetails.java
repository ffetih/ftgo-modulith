package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.shared.Address;

import java.util.List;

/** A restaurant as the other modules see it. It is a copy: a later change of the menu does not change it. */
public record RestaurantDetails(long id, String name, Address address, List<MenuItem> menu) {

  /**
   * @throws MenuItemNotFoundException if the menu has no such item
   */
  public MenuItem item(String itemId) {
    return menu.stream()
        .filter(item -> item.id().equals(itemId))
        .findFirst()
        .orElseThrow(() -> new MenuItemNotFoundException(id, itemId));
  }

}
