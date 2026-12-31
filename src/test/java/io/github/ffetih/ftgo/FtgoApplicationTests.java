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

import java.time.Instant;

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
    assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
  }

  @Test
  void givesEveryModuleItsOwnSchema() {
    assertThat(jdbc.sql("select schema_name from information_schema.schemata").query(String.class).list())
        .contains("consumers", "restaurants", "payments", "orders", "couriers", "tracking");
  }

  @Test
  void bringsAnOrderToTheConsumer() {
    var consumer = create("/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    var restaurant = create("/restaurants", """
        {
          "name": "Ocakbasi",
          "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
          "menu": [{"id": "1", "name": "Lentil soup", "price": 4.50}]
        }""");
    var courier = create("/couriers", """
        {"firstName": "Can", "lastName": "Demir"}""");
    assertThat(post(courier + "/on-duty", "")).hasStatusOk();

    var order = create("/orders", """
        {
          "consumerId": %s,
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "zip": "34710"},
          "items": [{"menuItemId": "1", "quantity": 2}],
          "cardToken": "any card"
        }""".formatted(id(consumer), id(restaurant)));
    var delivery = "/deliveries/" + id(order);
    await().untilAsserted(() -> assertThat(mvc.get().uri(order))
        .bodyJson().extractingPath("$.state").isEqualTo("PLACED"));
    assertThat(post(order + "/accept", "{\"readyBy\": \"" + Instant.now().plusSeconds(1800) + "\"}")).hasStatusOk();

    // the courier module hears about it a moment later
    await().untilAsserted(() -> assertThat(mvc.get().uri(delivery)).hasStatusOk()
        .bodyJson().extractingPath("$.state").isEqualTo("ASSIGNED"));

    assertThat(post(delivery + "/picked-up", "")).as("before the kitchen is done").hasStatus(HttpStatus.CONFLICT);
    assertThat(post(order + "/preparing", "")).hasStatusOk();
    assertThat(post(order + "/ready", "")).hasStatusOk();
    assertThat(post(delivery + "/picked-up", "")).hasStatusOk();
    assertThat(post(delivery + "/delivered", "")).hasStatusOk();

    assertThat(mvc.get().uri(courier)).bodyJson().extractingPath("$.state").isEqualTo("FREE");
    // every module has told its part of the story
    await().untilAsserted(() -> assertThat(mvc.get().uri("/tracking/" + id(order)))
        .bodyJson().extractingPath("$.steps[*].step").asArray().containsExactly(
            "RECEIVED", "PAID", "ACCEPTED", "COURIER_FOUND", "PREPARING", "READY", "ON_THE_WAY", "DELIVERED"));
  }

  private String create(String uri, String body) {
    var created = post(uri, body);
    assertThat(created).hasStatus(HttpStatus.CREATED);
    return created.getResponse().getHeader("Location");
  }

  private MvcTestResult post(String uri, String body) {
    return mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
  }

  private static String id(String location) {
    return location.substring(location.lastIndexOf('/') + 1);
  }

}
