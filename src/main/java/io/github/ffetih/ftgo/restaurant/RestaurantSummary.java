package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.shared.Address;

/** A restaurant in a list, without its menu. */
record RestaurantSummary(long id, String name, Address address) {
}
