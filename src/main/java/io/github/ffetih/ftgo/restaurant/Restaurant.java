package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.shared.Address;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(schema = "restaurants", name = "restaurants")
class Restaurant {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Two new menus at the same time would mix, so the second one fails. */
  @Version
  private long version;

  private String managerId;

  private String name;

  @Embedded
  private Address address;

  /** Where the statements go, if the restaurant wants them by mail. */
  private String contactEmail;

  @ElementCollection
  @CollectionTable(schema = "restaurants", name = "menu_items", joinColumns = @JoinColumn(name = "restaurant_id"))
  @OrderBy("id")
  private List<MenuItem> menu = new ArrayList<>();

  protected Restaurant() {
  }

  Restaurant(String managerId, String name, Address address, List<MenuItem> menu) {
    this.managerId = managerId;
    this.name = name;
    this.address = address;
    this.menu.addAll(menu);
  }

  boolean isManagedBy(String userId) {
    return managerId.equals(userId);
  }

  void replaceMenu(List<MenuItem> newMenu) {
    menu.clear();
    menu.addAll(newMenu);
  }

  void setContactEmail(String contactEmail) {
    this.contactEmail = contactEmail;
  }

  String getContactEmail() {
    return contactEmail;
  }

  Long getId() {
    return id;
  }

  RestaurantSummary toSummary() {
    return new RestaurantSummary(id, name, address);
  }

  RestaurantDetails toDetails() {
    return new RestaurantDetails(id, name, address, List.copyOf(menu));
  }

}
