package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.shared.Address;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Starts only this module. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class RestaurantModuleTests {

  private static final Address ADDRESS = new Address("Istiklal 1", null, "Istanbul", null, "34430");

  private static final MenuItem LENTIL_SOUP = new MenuItem("1", "Lentil soup", Money.of("4.50"));

  private static final MenuItem ADANA_KEBAB = new MenuItem("2", "Adana kebab", Money.of("12.50"));

  private static final RequestPostProcessor OWNER = restaurant("owner");

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private Restaurants restaurants;

  @Autowired
  private RestaurantRepository repository;

  @Autowired
  private JdbcClient jdbc;

  @Test
  void createsARestaurantAndReadsItBack() {
    var created = mvc.post().uri("/restaurants").with(OWNER).contentType(MediaType.APPLICATION_JSON)
        .content("""
            {
              "name": "Ocakbasi",
              "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
              "menu": [
                {"id": "1", "name": "Lentil soup", "price": 4.5},
                {"id": "2", "name": "Adana kebab", "price": 12.50}
              ]
            }""")
        .exchange();

    assertThat(created).hasStatus(HttpStatus.CREATED);
    assertThat(mvc.get().uri(created.getResponse().getHeader("Location")))
        .hasStatusOk()
        .bodyJson()
        .isLenientlyEqualTo("""
            {
              "name": "Ocakbasi",
              "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
              "menu": [
                {"id": "1", "name": "Lentil soup", "price": 4.50},
                {"id": "2", "name": "Adana kebab", "price": 12.50}
              ]
            }""");
  }

  @Test
  void listsAllRestaurantsAndMine() {
    var mine = repository.save(new Restaurant("the lister", "Aaa", ADDRESS, List.of(LENTIL_SOUP, ADANA_KEBAB)));
    var other = repository.save(new Restaurant("rival", "Aab", ADDRESS, List.of(LENTIL_SOUP)));

    assertThat(mvc.get().uri("/restaurants")).hasStatusOk().bodyJson().extractingPath("$[*].id").asArray()
        .contains(mine.getId().intValue(), other.getId().intValue());
    assertThat(mvc.get().uri("/restaurants/mine").with(restaurant("the lister"))).hasStatusOk()
        .bodyJson().isLenientlyEqualTo("""
            [{"id": %d, "name": "Aaa", "menu": [{"id": "1"}, {"id": "2"}]}]""".formatted(mine.getId()));
    assertThat(mvc.get().uri("/restaurants/mine").with(consumer("the lister"))).hasStatus(HttpStatus.FORBIDDEN);
    assertThat(restaurants.idsOf("the lister")).containsExactly(mine.getId());
  }

  @Test
  void replacesTheMenu() {
    long id = saveRestaurant();
    var before = restaurants.get(id);

    // item 1 gets a new price, item 2 goes, item 3 is new
    assertThat(mvc.put().uri("/restaurants/{id}/menu", id).with(OWNER).contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"menu": [
              {"id": "1", "name": "Lentil soup", "price": 5.00},
              {"id": "3", "name": "Baklava", "price": 6.00}
            ]}"""))
        .hasStatusOk();

    assertThat(restaurants.get(id).menu()).containsExactly(
        new MenuItem("1", "Lentil soup", Money.of("5.00")),
        new MenuItem("3", "Baklava", Money.of("6.00")));
    // who has read the restaurant before keeps the old price
    assertThat(before.item("1").price()).isEqualTo(Money.of("4.50"));
  }

  @Test
  void letsOnlyTheOwnerChangeTheMenu() {
    long id = saveRestaurant();
    var menu = """
        {"menu": [{"id": "1", "name": "Lentil soup", "price": 0.01}]}""";

    assertThat(mvc.put().uri("/restaurants/{id}/menu", id).with(restaurant("rival"))
        .contentType(MediaType.APPLICATION_JSON).content(menu)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.put().uri("/restaurants/{id}/menu", id).with(consumer("owner"))
        .contentType(MediaType.APPLICATION_JSON).content(menu)).hasStatus(HttpStatus.FORBIDDEN);

    assertThat(restaurants.get(id).item("1")).isEqualTo(LENTIL_SOUP);
    assertThat(restaurants.isManager(id, "owner")).isTrue();
    assertThat(restaurants.isManager(id, "rival")).isFalse();
  }

  @Test
  void keepsTheMailAddressForItself() {
    long id = saveRestaurant();

    assertThat(changeContact(id, OWNER, "\"rita@example.com\"")).hasStatusOk();

    assertThat(mvc.get().uri("/restaurants/{id}/contact", id).with(OWNER)).hasStatusOk().bodyJson()
        .isStrictlyEqualTo("""
            {"email": "rita@example.com", "confirmed": false}""");
    assertThat(mvc.get().uri("/restaurants/{id}", id)).hasStatusOk().bodyText().doesNotContain("rita@example.com");
    assertThat(mvc.get().uri("/restaurants/{id}/contact", id).with(restaurant("rival")))
        .hasStatus(HttpStatus.NOT_FOUND);
    assertThat(changeContact(id, restaurant("rival"), "\"rival@example.com\"")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(confirm(id, restaurant("rival"), codeOf(id))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(changeContact(id, OWNER, "\"not an address\"")).hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void usesAnAddressOnlyAfterTheCode(AssertablePublishedEvents events) {
    long id = saveRestaurant();
    changeContact(id, OWNER, "\"rita@example.com\"");
    assertThat(restaurants.contactOf(id)).isEmpty();
    var code = codeOf(id);
    events.assertThat()
        .contains(ContactConfirmationNeeded.class)
        .matching(event -> restaurants.contactCode(event.restaurantId(), event.codeId())
            .equals(Optional.of(new ContactCode("rita@example.com", code))));

    assertThat(confirm(id, OWNER, code)).hasStatusOk().bodyJson().isStrictlyEqualTo("""
        {"email": "rita@example.com", "confirmed": true}""");

    assertThat(restaurants.contactOf(id)).contains("rita@example.com");
    // a second click, and the same address again, change nothing
    assertThat(confirm(id, OWNER, code)).hasStatusOk();
    assertThat(changeContact(id, OWNER, "\"rita@example.com\"")).hasStatusOk();
    assertThat(restaurants.contactOf(id)).contains("rita@example.com");

    assertThat(changeContact(id, OWNER, "null")).hasStatusOk();
    assertThat(restaurants.contactOf(id)).isEmpty();
    assertThat(restaurants.get(id).menu()).hasSize(2);
  }

  @Test
  void letsNobodyGuessTheCode() {
    long id = saveRestaurant();
    changeContact(id, OWNER, "\"rita@example.com\"");
    var code = codeOf(id);
    var wrong = code.equals("00000000") ? "11111111" : "00000000";

    for (int i = 0; i < 5; i++) {
      assertThat(confirm(id, OWNER, wrong)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    assertThat(confirm(id, OWNER, code)).hasStatus(HttpStatus.CONFLICT);
    assertThat(restaurants.contactOf(id)).isEmpty();
  }

  @Test
  void takesNoOldCode() {
    long id = saveRestaurant();
    changeContact(id, OWNER, "\"rita@example.com\"");
    var old = codeOf(id);
    waited(id, "61 minutes");
    assertThat(confirm(id, OWNER, old)).hasStatus(HttpStatus.CONFLICT);

    // the same address again means: a new code
    assertThat(changeContact(id, OWNER, "\"rita@example.com\"")).hasStatusOk();

    assertThat(confirm(id, OWNER, codeOf(id))).hasStatusOk();
  }

  @Test
  void sendsNotMoreThanOneCodeInAMinute() {
    long id = saveRestaurant();
    changeContact(id, OWNER, "\"rita@example.com\"");

    assertThat(changeContact(id, OWNER, "\"other@example.com\"")).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
    // to take the address away does not help
    assertThat(changeContact(id, OWNER, "null")).hasStatusOk();
    assertThat(changeContact(id, OWNER, "\"other@example.com\"")).hasStatus(HttpStatus.TOO_MANY_REQUESTS);

    waited(id, "61 seconds");
    assertThat(changeContact(id, OWNER, "\"other@example.com\"")).hasStatusOk();
  }

  @Test
  void sendsNotManyCodesForManyRestaurants() {
    long id = 0;
    for (int i = 0; i <= Contacts.RESTAURANTS_IN_AN_HOUR; i++) {
      var restaurant = new Restaurant("has many", "Ocakbasi " + i, ADDRESS, List.of(LENTIL_SOUP));
      if (i < Contacts.RESTAURANTS_IN_AN_HOUR) {
        restaurant.newContact("rita@example.com", UUID.randomUUID(), "12345678", Instant.now());
      }
      id = repository.save(restaurant).getId();
    }

    assertThat(changeContact(id, restaurant("has many"), "\"rita@example.com\""))
        .hasStatus(HttpStatus.TOO_MANY_REQUESTS);
  }

  @Test
  void letsOnlyOneOfTwoNewMenusWin() {
    long id = saveRestaurant();
    var first = repository.findById(id).orElseThrow();
    var second = repository.findById(id).orElseThrow();

    first.replaceMenu(List.of(LENTIL_SOUP));
    repository.save(first);
    second.replaceMenu(List.of(ADANA_KEBAB));

    assertThatThrownBy(() -> repository.save(second)).isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(restaurants.get(id).menu()).containsExactly(LENTIL_SOUP);
  }

  @Test
  void refusesAMenuWithTheSameIdTwice() {
    assertThat(mvc.put().uri("/restaurants/{id}/menu", saveRestaurant()).with(OWNER)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"menu": [
              {"id": "1", "name": "Lentil soup", "price": 5.00},
              {"id": "1", "name": "Baklava", "price": 6.00}
            ]}"""))
        .hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void refusesAWrongPrice() {
    long id = saveRestaurant();
    for (var price : List.of("-1", "0.001", "null")) {
      assertThat(mvc.put().uri("/restaurants/{id}/menu", id).with(OWNER).contentType(MediaType.APPLICATION_JSON)
          .content("""
              {"menu": [{"id": "1", "name": "Lentil soup", "price": %s}]}""".formatted(price)))
          .as("price %s", price)
          .hasStatus(HttpStatus.BAD_REQUEST);
    }
  }

  @Test
  void doesNotFindAnUnknownRestaurant() {
    assertThat(mvc.get().uri("/restaurants/999999")).hasStatus(HttpStatus.NOT_FOUND);
    assertThatThrownBy(() -> restaurants.get(999999)).isInstanceOf(RestaurantNotFoundException.class);
  }

  @Test
  void doesNotFindAnItemThatIsNotOnTheMenu() {
    var restaurant = restaurants.get(saveRestaurant());

    assertThat(restaurant.item("2")).isEqualTo(ADANA_KEBAB);
    assertThatThrownBy(() -> restaurant.item("9")).isInstanceOf(MenuItemNotFoundException.class);
  }

  private MvcTestResult changeContact(long id, RequestPostProcessor user, String email) {
    return mvc.put().uri("/restaurants/{id}/contact", id).with(user).contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\": %s}".formatted(email)).exchange();
  }

  private MvcTestResult confirm(long id, RequestPostProcessor user, String code) {
    return mvc.post().uri("/restaurants/{id}/contact/confirmation", id).with(user)
        .contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"%s\"}".formatted(code)).exchange();
  }

  private String codeOf(long id) {
    return jdbc.sql("select contact_code from restaurants.restaurants where id = :id").param("id", id)
        .query(String.class).single();
  }

  private void waited(long id, String time) {
    jdbc.sql("""
            update restaurants.restaurants
            set contact_code_at = contact_code_at - cast(:time as interval)
            where id = :id""")
        .param("time", time).param("id", id).update();
  }

  private long saveRestaurant() {
    return repository.save(new Restaurant("owner", "Ocakbasi", ADDRESS, List.of(LENTIL_SOUP, ADANA_KEBAB)))
        .toDetails().id();
  }

}
