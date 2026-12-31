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
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Instant;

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

  private String consumerId;

  private String restaurantId;

  @BeforeEach
  void createAConsumerAndARestaurant() {
    consumerId = create("/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    restaurantId = create("/restaurants", """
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
    var orderId = create("/orders", order(consumerId, restaurantId, """
        {"menuItemId": "1", "quantity": 2}, {"menuItemId": "2", "quantity": 1}"""));

    assertThat(mvc.get().uri("/orders/" + orderId)).hasStatusOk().bodyJson().isLenientlyEqualTo("""
        {
          "consumerId": %s,
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "state": "Kadikoy", "zip": "34710"},
          "lines": [
            {"menuItemId": "1", "name": "Lentil soup", "price": 4.50, "quantity": 2},
            {"menuItemId": "2", "name": "Adana kebab", "price": 12.50, "quantity": 1}
          ],
          "total": 21.50
        }""".formatted(consumerId, restaurantId));
  }

  @Test
  void keepsThePriceWhenTheMenuChanges() {
    var orderId = placeOrder();

    assertThat(mvc.put().uri("/restaurants/" + restaurantId + "/menu").contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"menu": [{"id": "1", "name": "Lentil soup", "price": 9.00}]}""")).hasStatusOk();

    assertThat(mvc.get().uri("/orders/" + orderId)).bodyJson().extractingPath("$.total").isEqualTo(4.5);
  }

  @Test
  void refusesWhatItCannotSell() {
    var before = repository.count();

    assertThat(post("/orders", order("999999", restaurantId, """
        {"menuItemId": "1", "quantity": 1}"""))).as("consumer").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(post("/orders", order(consumerId, "999999", """
        {"menuItemId": "1", "quantity": 1}"""))).as("restaurant").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    assertThat(post("/orders", order(consumerId, restaurantId, """
        {"menuItemId": "9", "quantity": 1}"""))).as("item").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    // 41 * 12.50 = 512.50, the limit is 500.00
    assertThat(post("/orders", order(consumerId, restaurantId, """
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
      assertThat(post("/orders", order(consumerId, restaurantId, items)))
          .as("items %s", items)
          .hasStatus(HttpStatus.BAD_REQUEST);
    }
  }

  @Test
  void stopsWhenTheCardIsDeclined() {
    var orderId = create("/orders", order(consumerId, restaurantId, """
        {"menuItemId": "1", "quantity": 1}""", "declined"));

    waitForState("/orders/" + orderId, "PAYMENT_DECLINED");
    assertThat(post("/orders/" + orderId + "/cancel", "")).hasStatus(HttpStatus.CONFLICT);
  }

  @Test
  void givesTheMoneyBackWhenTheOrderIsCancelled() {
    var orderId = placeOrder();
    waitForState("/payments/" + orderId, "PAID");

    assertThat(post("/orders/" + orderId + "/cancel", "")).hasStatusOk();

    waitForState("/payments/" + orderId, "REFUNDED");
  }

  @Test
  void goesThroughTheKitchen() {
    var orderId = placeOrder();
    var readyBy = Instant.now().plusSeconds(1800);

    assertThat(post("/orders/" + orderId + "/accept", "{\"readyBy\": \"" + readyBy + "\"}")).hasStatusOk();
    assertThat(post("/orders/" + orderId + "/preparing", "")).hasStatusOk();
    assertThat(post("/orders/" + orderId + "/cancel", "")).hasStatus(HttpStatus.CONFLICT);
    assertThat(post("/orders/" + orderId + "/ready", "")).hasStatusOk();

    assertThat(mvc.get().uri("/orders/" + orderId)).bodyJson().extractingPath("$.state").isEqualTo("READY");
  }

  @Test
  void tellsTheOthersWhatHappened(AssertablePublishedEvents events) {
    var orderId = placeOrder();
    var readyBy = Instant.now().plusSeconds(1800);

    post("/orders/" + orderId + "/accept", "{\"readyBy\": \"" + readyBy + "\"}");
    post("/orders/" + orderId + "/cancel", "");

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
    assertThat(post("/orders/" + placeOrder() + "/accept", """
        {"readyBy": "2020-01-01T00:00:00Z"}""")).hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void doesNotFindAnUnknownOrder() {
    assertThat(mvc.get().uri("/orders/999999")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(post("/orders/999999/cancel", "")).hasStatus(HttpStatus.NOT_FOUND);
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
    var orderId = create("/orders", order(consumerId, restaurantId, """
        {"menuItemId": "1", "quantity": 1}"""));
    waitForState("/orders/" + orderId, "PLACED");
    return orderId;
  }

  private void waitForState(String uri, String state) {
    await().untilAsserted(() -> assertThat(mvc.get().uri(uri)).bodyJson().extractingPath("$.state").isEqualTo(state));
  }

  private static String order(String consumerId, String restaurantId, String items) {
    return order(consumerId, restaurantId, items, "any card");
  }

  private static String order(String consumerId, String restaurantId, String items, String cardToken) {
    return """
        {
          "consumerId": %s,
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "state": "Kadikoy", "zip": "34710"},
          "items": [%s],
          "cardToken": "%s"
        }""".formatted(consumerId, restaurantId, items, cardToken);
  }

  private String create(String uri, String body) {
    var created = post(uri, body);
    assertThat(created).hasStatus(HttpStatus.CREATED);
    return created.getResponse().getHeader("Location").substring(uri.length() + 1);
  }

  private MvcTestResult post(String uri, String body) {
    return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
  }

}
