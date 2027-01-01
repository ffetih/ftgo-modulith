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
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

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
    assertThat(restaurants.contactOf(id)).isEmpty();

    assertThat(changeContact(id, OWNER, "\"rita@example.com\"")).hasStatusOk();

    assertThat(restaurants.contactOf(id)).contains("rita@example.com");
    assertThat(mvc.get().uri("/restaurants/{id}/contact", id).with(OWNER)).hasStatusOk().bodyJson()
        .isStrictlyEqualTo("""
            {"email": "rita@example.com"}""");
    assertThat(mvc.get().uri("/restaurants/{id}", id)).hasStatusOk().bodyText().doesNotContain("rita@example.com");
    assertThat(mvc.get().uri("/restaurants/{id}/contact", id).with(restaurant("rival")))
        .hasStatus(HttpStatus.NOT_FOUND);
    assertThat(changeContact(id, restaurant("rival"), "\"rival@example.com\"")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(changeContact(id, OWNER, "\"not an address\"")).hasStatus(HttpStatus.BAD_REQUEST);

    assertThat(changeContact(id, OWNER, "null")).hasStatusOk();
    assertThat(restaurants.contactOf(id)).isEmpty();
    assertThat(restaurants.get(id).menu()).hasSize(2);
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

  private long saveRestaurant() {
    return repository.save(new Restaurant("owner", "Ocakbasi", ADDRESS, List.of(LENTIL_SOUP, ADANA_KEBAB)))
        .toDetails().id();
  }

}
