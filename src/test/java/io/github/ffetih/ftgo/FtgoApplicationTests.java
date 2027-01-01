package io.github.ffetih.ftgo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;

import static io.github.ffetih.ftgo.TestUsers.admin;
import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.courier;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class FtgoApplicationTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private JdbcClient jdbc;

  @Test
  void isHealthy() {
    for (var path : List.of("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")) {
      assertThat(mvc.get().uri(path)).as(path).hasStatusOk();
    }
  }

  @Test
  void answersInJsonAlsoWhenSomebodyPrefersXml() {
    assertThat(mvc.get().uri("/restaurants").header("Accept", "application/xml, */*;q=0.1")).hasStatusOk()
        .hasContentTypeCompatibleWith(MediaType.APPLICATION_JSON);
  }

  @Test
  void givesEveryModuleItsOwnSchema() {
    assertThat(jdbc.sql("select schema_name from information_schema.schemata").query(String.class).list())
        .contains("consumers", "restaurants", "payments", "orders", "couriers", "tracking", "reviews", "reports",
            "notifications", "sessions");
  }

  @Test
  void bringsAnOrderToTheConsumer() {
    create(consumer("ada"), "/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    var restaurant = create(restaurant("ocakbasi"), "/restaurants", """
        {
          "name": "Ocakbasi",
          "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
          "menu": [{"id": "1", "name": "Lentil soup", "price": 4.50}]
        }""");
    var courier = create(courier("can"), "/couriers", """
        {"firstName": "Can", "lastName": "Demir"}""");
    assertThat(post(courier("can"), courier + "/on-duty", "")).hasStatusOk();

    var order = create(consumer("ada"), "/orders", """
        {
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "zip": "34710"},
          "items": [{"menuItemId": "1", "quantity": 2}],
          "cardToken": "any card"
        }""".formatted(id(restaurant)));
    var delivery = "/deliveries/" + id(order);
    await().untilAsserted(() -> assertThat(mvc.get().uri(order).with(consumer("ada")))
        .bodyJson().extractingPath("$.state").isEqualTo("PLACED"));
    var readyBy = Instant.now().plusSeconds(1800);
    assertThat(post(restaurant("ocakbasi"), order + "/accept", "{\"readyBy\": \"" + readyBy + "\"}")).hasStatusOk();

    // the courier module hears about it a moment later
    await().untilAsserted(() -> assertThat(mvc.get().uri(delivery).with(courier("can"))).hasStatusOk()
        .bodyJson().extractingPath("$.state").isEqualTo("ASSIGNED"));

    assertThat(post(courier("can"), delivery + "/picked-up", ""))
        .as("before the kitchen is done").hasStatus(HttpStatus.CONFLICT);
    assertThat(post(restaurant("ocakbasi"), order + "/preparing", "")).hasStatusOk();
    assertThat(post(restaurant("ocakbasi"), order + "/ready", "")).hasStatusOk();
    assertThat(post(courier("can"), delivery + "/picked-up", "")).hasStatusOk();
    assertThat(post(courier("can"), delivery + "/delivered", "")).hasStatusOk();

    assertThat(mvc.get().uri(courier).with(courier("can"))).bodyJson().extractingPath("$.state").isEqualTo("FREE");
    // every module has told its part of the story
    await().untilAsserted(() -> assertThat(mvc.get().uri("/tracking/" + id(order)).with(consumer("ada")))
        .bodyJson().extractingPath("$.steps[*].step").asArray().containsExactly(
            "RECEIVED", "PAID", "ACCEPTED", "COURIER_FOUND", "PREPARING", "READY", "ON_THE_WAY", "DELIVERED"));
    await().untilAsserted(() -> assertThat(post(consumer("ada"), "/reviews", """
        {"orderId": %s, "stars": 5}""".formatted(id(order)))).hasStatus(HttpStatus.CREATED));
    assertThat(post(consumer("other"), "/reviews", """
        {"orderId": %s, "stars": 1}""".formatted(id(order)))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/reviews/" + id(order)).with(consumer("other"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/reviews/ratings?restaurant=" + id(restaurant)))
        .bodyJson().extractingPath("$[0].average").isEqualTo(5.0);
    await().untilAsserted(() -> assertThat(mvc.get().uri("/reports/restaurants").with(admin("amy"))).bodyJson()
        .isLenientlyEqualTo("""
            [{"name": "Ocakbasi", "numbers": {"orders": 1, "delivered": 1, "revenue": 9.00}}]"""));
    await().untilAsserted(() -> assertThat(mvc.get().uri("/reports/couriers").with(admin("amy"))).bodyJson()
        .isLenientlyEqualTo("""
            [{"courierId": %s, "name": "Can", "delivered": 1}]""".formatted(id(courier))));
    assertThat(mvc.get().uri("/tracking/" + id(order)).with(restaurant("ocakbasi"))).hasStatusOk();
    assertThat(mvc.get().uri("/tracking/" + id(order)).with(restaurant("rival"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/tracking/" + id(order)).with(consumer("other"))).hasStatus(HttpStatus.NOT_FOUND);
  }

  private String create(RequestPostProcessor user, String uri, String body) {
    var created = post(user, uri, body);
    assertThat(created).hasStatus(HttpStatus.CREATED);
    return created.getResponse().getHeader("Location");
  }

  private MvcTestResult post(RequestPostProcessor user, String uri, String body) {
    return mvc.post().uri(uri).with(user).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
  }

  private static String id(String location) {
    return location.substring(location.lastIndexOf('/') + 1);
  }

}
