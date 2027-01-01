package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Starts this module and the modules that it uses. It reaches them only from outside, over HTTP. */
@ApplicationModuleTest(BootstrapMode.DIRECT_DEPENDENCIES)
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class OrderModuleTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private OrderRepository repository;

  @Autowired
  private Orders orders;

  @Autowired
  private JdbcClient jdbc;

  private String consumerId;

  private String managerId;

  private RequestPostProcessor consumer;

  private RequestPostProcessor restaurant;

  private String restaurantId;

  @BeforeEach
  void createAConsumerAndARestaurant() {
    consumerId = UUID.randomUUID().toString();
    managerId = UUID.randomUUID().toString();
    consumer = consumer(consumerId);
    restaurant = restaurant(managerId);
    create(consumer, "/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    restaurantId = create(restaurant, "/restaurants", """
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
  void takesThePricesFromTheMenu() {
    var orderId = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 2}, {"menuItemId": "2", "quantity": 1}"""));

    assertThat(mvc.get().uri("/orders/" + orderId).with(consumer)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
        {
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "state": "Kadikoy", "zip": "34710"},
          "lines": [
            {"menuItemId": "1", "name": "Lentil soup", "price": 4.50, "quantity": 2},
            {"menuItemId": "2", "name": "Adana kebab", "price": 12.50, "quantity": 1}
          ],
          "total": 21.50
        }""".formatted(restaurantId));
  }

  @Test
  void keepsThePriceWhenTheMenuChanges() {
    var orderId = placeOrder();

    assertThat(mvc.put().uri("/restaurants/" + restaurantId + "/menu").with(restaurant)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"menu": [{"id": "1", "name": "Lentil soup", "price": 9.00}]}""")).hasStatusOk();

    assertThat(mvc.get().uri("/orders/" + orderId).with(consumer)).bodyJson().extractingPath("$.total").isEqualTo(4.5);
  }

  @Test
  void refusesWhatItCannotSell() {
    var before = repository.count();

    assertThat(post(consumer("nobody"), "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 1}"""))).as("consumer").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(post(consumer, "/orders", order("999999", """
        {"menuItemId": "1", "quantity": 1}"""))).as("restaurant").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(post(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "9", "quantity": 1}"""))).as("item").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    // 41 * 12.50 = 512.50, the limit is 500.00
    assertThat(post(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "2", "quantity": 41}"""))).as("limit").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
        .bodyJson().extractingPath("$.detail").isEqualTo("The order is 512.50, but the limit is 500.00");

    assertThat(repository.count()).isEqualTo(before);
  }

  @Test
  void refusesAWrongRequest() {
    for (var items : new String[] {
        "",
        "{\"menuItemId\": \"1\", \"quantity\": 0}",
        "{\"menuItemId\": \"1\"}",
        "{\"menuItemId\": \"1\", \"quantity\": 1}, {\"menuItemId\": \"1\", \"quantity\": 2}"}) {
      assertThat(post(consumer, "/orders", order(restaurantId, items)))
          .as("items %s", items)
          .hasStatus(HttpStatus.BAD_REQUEST);
    }
  }

  @Test
  void stopsWhenTheCardIsDeclined() {
    var orderId = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 1}""", "declined"));

    waitForState("/orders/" + orderId, "PAYMENT_DECLINED");
    assertThat(post(consumer, "/orders/" + orderId + "/cancel", "")).hasStatus(HttpStatus.CONFLICT);
  }

  @Test
  void isNotCancelledWhenTheBankWasFaster() {
    var orderId = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 1}""", "declined"));
    waitForState("/orders/" + orderId, "PAYMENT_DECLINED");
    // the payment knows it already, and the order does not
    jdbc.sql("update orders.orders set state = 'AWAITING_PAYMENT' where id = :id").param("id", Long.valueOf(orderId))
        .update();

    assertThat(post(consumer, "/orders/" + orderId + "/cancel", "")).hasStatus(HttpStatus.CONFLICT);

    assertThat(mvc.get().uri("/orders/" + orderId).with(consumer))
        .bodyJson().extractingPath("$.state").isEqualTo("AWAITING_PAYMENT");
  }

  @Test
  void givesTheMoneyBackWhenTheOrderIsCancelled() {
    var orderId = placeOrder();
    waitForState("/payments/" + orderId, "PAID");

    assertThat(post(consumer, "/orders/" + orderId + "/cancel", "")).hasStatusOk();

    waitForState("/payments/" + orderId, "REFUNDED");
  }

  @Test
  void givesTheMoneyBackAlsoAfterTheRestaurantHasAccepted() {
    var orderId = placeOrder();
    var readyBy = Instant.now().plusSeconds(1800);
    assertThat(post(restaurant, "/orders/" + orderId + "/accept", "{\"readyBy\": \"" + readyBy + "\"}")).hasStatusOk();

    assertThat(post(restaurant, "/orders/" + orderId + "/cancel", "")).hasStatusOk();

    waitForState("/payments/" + orderId, "REFUNDED");
  }

  @Test
  void takesTheTotalOfTheOrderAndTellsOnlyWhoPays() {
    var payment = "/payments/" + placeOrder();

    assertThat(mvc.get().uri(payment).with(consumer)).bodyJson().extractingPath("$.amount").isEqualTo(4.5);
    assertThat(mvc.get().uri(payment).with(consumer("somebody else"))).hasStatus(HttpStatus.NOT_FOUND);
  }

  @Test
  void isOnlyForThePeopleOfThisOrder() {
    var order = "/orders/" + placeOrder();
    var readyBy = "{\"readyBy\": \"" + Instant.now().plusSeconds(1800) + "\"}";
    var otherConsumer = consumer("somebody else");
    var otherRestaurant = restaurant("the rival");

    assertThat(mvc.get().uri(order).with(restaurant)).hasStatusOk();
    assertThat(mvc.get().uri(order).with(otherConsumer)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri(order).with(otherRestaurant)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post(otherConsumer, order + "/cancel", "")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post(otherRestaurant, order + "/accept", readyBy)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post(otherRestaurant, order + "/cancel", "")).hasStatus(HttpStatus.NOT_FOUND);
    // the consumer cannot play the restaurant
    assertThat(post(consumer, order + "/accept", readyBy)).hasStatus(HttpStatus.FORBIDDEN);

    assertThat(mvc.get().uri(order).with(consumer)).bodyJson().extractingPath("$.state").isEqualTo("PLACED");
  }

  @Test
  void listsMyOrdersTheNewestFirst() {
    assertThat(mvc.get().uri("/orders").with(consumer)).hasStatusOk().bodyJson().isEqualTo("[]");
    var first = placeOrder();
    var second = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 2}, {"menuItemId": "2", "quantity": 1}"""));

    var list = mvc.get().uri("/orders").with(consumer).exchange();
    assertThat(list).bodyJson().extractingPath("$[*].id").asArray()
        .containsExactly(Integer.valueOf(second), Integer.valueOf(first));
    assertThat(list).bodyJson().extractingPath("$[0].restaurantName").isEqualTo("Ocakbasi");
    assertThat(list).bodyJson().extractingPath("$[*].total").asArray().containsExactly(21.5, 4.5);
    assertThat(list).bodyJson().extractingPath("$[0].lines[*].quantity").asArray().containsExactly(2, 1);
    assertThat(mvc.get().uri("/orders").with(consumer("nobody yet"))).hasStatusOk().bodyJson().isEqualTo("[]");
    assertThat(mvc.get().uri("/orders").with(restaurant)).hasStatus(HttpStatus.FORBIDDEN);
  }

  @Test
  void showsTheKitchenOnlyItsPaidOrders() {
    var paid = placeOrder();
    var declined = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 1}""", "declined"));
    waitForState("/orders/" + declined, "PAYMENT_DECLINED");
    var list = "/orders?restaurantId=" + restaurantId;

    assertThat(mvc.get().uri(list).with(restaurant)).hasStatusOk()
        .bodyJson().extractingPath("$[*].id").asArray().containsExactly(Integer.valueOf(paid));
    assertThat(mvc.get().uri(list).with(restaurant("the rival"))).hasStatusOk().bodyJson().isEqualTo("[]");
    assertThat(mvc.get().uri(list).with(consumer)).hasStatus(HttpStatus.FORBIDDEN);
    // and it also does not help to guess the number
    assertThat(mvc.get().uri("/orders/" + declined).with(restaurant)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post(restaurant, "/orders/" + declined + "/cancel", "")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(orders.isVisibleTo(Long.parseLong(declined), managerId)).isFalse();
    assertThat(orders.isVisibleTo(Long.parseLong(declined), consumerId)).isTrue();
    assertThat(orders.visibleTo(List.of(Long.valueOf(paid), Long.valueOf(declined)), managerId))
        .containsExactly(Long.valueOf(paid));
  }

  @Test
  void knowsWhoMaySeeWhichOrders() {
    var mine = Long.valueOf(placeOrder());
    var asked = List.of(mine, 999999L);

    assertThat(orders.visibleTo(asked, consumerId)).containsExactly(mine);
    assertThat(orders.visibleTo(asked, managerId)).containsExactly(mine);
    assertThat(orders.visibleTo(asked, "somebody else")).isEmpty();
    assertThat(orders.restaurantOfMyOrder(mine, consumerId)).contains(Long.valueOf(restaurantId));
    assertThat(orders.restaurantOfMyOrder(mine, managerId)).isEmpty();
    assertThat(orders.restaurantOfMyOrder(mine, "somebody else")).isEmpty();
  }

  @Test
  void goesThroughTheKitchen() {
    var orderId = placeOrder();
    var readyBy = Instant.now().plusSeconds(1800);

    assertThat(post(restaurant, "/orders/" + orderId + "/accept", "{\"readyBy\": \"" + readyBy + "\"}")).hasStatusOk();
    assertThat(post(restaurant, "/orders/" + orderId + "/preparing", "")).hasStatusOk();
    assertThat(post(consumer, "/orders/" + orderId + "/cancel", "")).hasStatus(HttpStatus.CONFLICT);
    assertThat(post(restaurant, "/orders/" + orderId + "/ready", "")).hasStatusOk();

    assertThat(mvc.get().uri("/orders/" + orderId).with(consumer))
        .bodyJson().extractingPath("$.state").isEqualTo("READY");
  }

  @Test
  void tellsTheOthersWhatHappened(AssertablePublishedEvents events) {
    var orderId = placeOrder();
    var readyBy = Instant.now().plusSeconds(1800);

    post(restaurant, "/orders/" + orderId + "/accept", "{\"readyBy\": \"" + readyBy + "\"}");
    post(consumer, "/orders/" + orderId + "/cancel", "");

    events.assertThat()
        .contains(OrderAccepted.class)
        .matching(event -> event.orderId() == Long.parseLong(orderId)
            && event.restaurantName().equals("Ocakbasi")
            && event.restaurantAddress().street1().equals("Istiklal 1")
            && event.deliveryAddress().street1().equals("Bagdat 5")
            && event.readyBy().equals(readyBy))
        .and()
        .contains(OrderCancelled.class)
        .matching(event -> event.orderId() == Long.parseLong(orderId));
  }

  @Test
  void refusesATimeInThePast() {
    assertThat(post(restaurant, "/orders/" + placeOrder() + "/accept", """
        {"readyBy": "2020-01-01T00:00:00Z"}""")).hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void doesNotFindAnUnknownOrder() {
    assertThat(mvc.get().uri("/orders/999999").with(consumer)).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post(consumer, "/orders/999999/cancel", "")).hasStatus(HttpStatus.NOT_FOUND);
  }

  @Test
  void letsOnlyOneOfTwoChangesWin() {
    // the restaurant and the consumer both read the order while it is PLACED
    var id = Long.valueOf(placeOrder());
    var seenByTheRestaurant = repository.findById(id).orElseThrow();
    var seenByTheConsumer = repository.findById(id).orElseThrow();

    seenByTheRestaurant.accept(Instant.now().plusSeconds(1800));
    repository.save(seenByTheRestaurant);
    seenByTheConsumer.cancel();

    assertThatThrownBy(() -> repository.save(seenByTheConsumer))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(repository.findById(id).orElseThrow().getState()).isEqualTo(OrderState.ACCEPTED);
  }

  private String placeOrder() {
    var orderId = create(consumer, "/orders", order(restaurantId, """
        {"menuItemId": "1", "quantity": 1}"""));
    waitForState("/orders/" + orderId, "PLACED");
    return orderId;
  }

  private void waitForState(String uri, String state) {
    await().untilAsserted(() -> assertThat(mvc.get().uri(uri).with(consumer))
        .bodyJson().extractingPath("$.state").isEqualTo(state));
  }

  private static String order(String restaurantId, String items) {
    return order(restaurantId, items, "any card");
  }

  private static String order(String restaurantId, String items, String cardToken) {
    return """
        {
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "state": "Kadikoy", "zip": "34710"},
          "items": [%s],
          "cardToken": "%s"
        }""".formatted(restaurantId, items, cardToken);
  }

  private String create(RequestPostProcessor user, String uri, String body) {
    var created = post(user, uri, body);
    assertThat(created).hasStatus(HttpStatus.CREATED);
    return created.getResponse().getHeader("Location").substring(uri.length() + 1);
  }

  private MvcTestResult post(RequestPostProcessor user, String uri, String body) {
    return mvc.post().uri(uri).with(user).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
  }

}
