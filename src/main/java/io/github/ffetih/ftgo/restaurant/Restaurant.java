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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(schema = "restaurants", name = "restaurants")
class Restaurant {

  private static final Duration CODE_IS_GOOD_FOR = Duration.ofHours(1);

  private static final Duration BETWEEN_TWO_CODES = Duration.ofMinutes(1);

  private static final int ATTEMPTS = 5;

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

  private boolean contactConfirmed;

  private String contactCode;

  private UUID contactCodeId;

  /** Stays when the address goes, or a restaurant could send as many mails as it wants to other people. */
  private Instant contactCodeAt;

  private int contactCodeAttempts;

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

  void newContact(String email, UUID codeId, String code, Instant now) {
    contactEmail = email;
    contactConfirmed = false;
    contactCode = code;
    contactCodeId = codeId;
    contactCodeAt = now;
    contactCodeAttempts = 0;
  }

  void forgetContact() {
    contactEmail = null;
    contactConfirmed = false;
    contactCode = null;
    contactCodeId = null;
  }

  Contacts.Attempt confirmContact(String code, Instant now) {
    if (contactConfirmed) {
      return Contacts.Attempt.CONFIRMED;
    }
    if (!hasOpenCode(now)) {
      return Contacts.Attempt.CLOSED;
    }
    if (!contactCode.equals(code)) {
      contactCodeAttempts++;
      return Contacts.Attempt.WRONG;
    }
    contactConfirmed = true;
    contactCode = null;
    contactCodeId = null;
    return Contacts.Attempt.CONFIRMED;
  }

  boolean hasConfirmed(String email) {
    return contactConfirmed && email.equals(contactEmail);
  }

  boolean hasJustGotACode(Instant now) {
    return contactCodeAt != null && now.isBefore(contactCodeAt.plus(BETWEEN_TWO_CODES));
  }

  /** The code to send, or null if this is no longer the right one. */
  ContactCode openCode(UUID codeId, Instant now) {
    return codeId.equals(contactCodeId) && hasOpenCode(now) ? new ContactCode(contactEmail, contactCode) : null;
  }

  private boolean hasOpenCode(Instant now) {
    return contactCode != null && contactCodeAttempts < ATTEMPTS && now.isBefore(contactCodeAt.plus(CODE_IS_GOOD_FOR));
  }

  boolean isContactConfirmed() {
    return contactConfirmed;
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
