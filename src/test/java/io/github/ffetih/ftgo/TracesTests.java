package io.github.ffetih.ftgo;

import io.github.ffetih.ftgo.payment.FakeStripe;
import io.micrometer.tracing.Span.Kind;
import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanReporter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = "management.opentelemetry.tracing.export.schedule-delay=100ms")
@AutoConfigureMockMvc
@Import({TestDatabase.class, TracesTests.Collector.class})
class TracesTests {

  private static final FakeStripe STRIPE = FakeStripe.start();

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private Collector collector;

  @DynamicPropertySource
  static void useTheFake(DynamicPropertyRegistry registry) {
    registry.add("ftgo.stripe.secret-key", () -> "sk_test_fake");
    registry.add("ftgo.stripe.webhook-secret", () -> FakeStripe.WEBHOOK_SECRET);
    registry.add("ftgo.stripe.base-url", STRIPE::url);
  }

  @AfterAll
  static void stop() {
    STRIPE.close();
  }

  /** Two events and two other threads are between the request and the call to Stripe. */
  @Test
  void followsAnOrderToStripe() {
    create(consumer("ada"), "/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    var restaurant = create(restaurant("ocakbasi"), "/restaurants", """
        {
          "name": "Ocakbasi",
          "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
          "menu": [{"id": "1", "name": "Lentil soup", "price": 4.50}]
        }""");

    create(consumer("ada"), "/orders", """
        {
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "zip": "34710"},
          "items": [{"menuItemId": "1", "quantity": 2}],
          "cardToken": "pm_card_visa"
        }""".formatted(restaurant.substring(restaurant.lastIndexOf('/') + 1)));

    await().untilAsserted(() -> {
      var order = collector.spans.stream().filter(span -> span.getName().equals("http post /orders")).findAny();
      assertThat(order).isPresent();
      assertThat(collector.spans)
          .filteredOn(span -> span.getKind() == Kind.CLIENT)
          .isNotEmpty()
          .allMatch(span -> span.getTraceId().equals(order.get().getTraceId()));
    });
  }

  @Test
  void leavesTheHealthChecksOut() {
    assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
    assertThat(mvc.get().uri("/reviews/ratings?restaurant=1")).hasStatusOk();

    await().untilAsserted(() -> assertThat(collector.spans).extracting(FinishedSpan::getName)
        .contains("http get /reviews/ratings"));
    assertThat(collector.spans).extracting(FinishedSpan::getName).noneMatch(name -> name.contains("actuator"));
  }

  private String create(RequestPostProcessor user, String uri, String body) {
    var created = mvc.post().uri(uri).with(user).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    assertThat(created).hasStatus(HttpStatus.CREATED);
    return created.getResponse().getHeader("Location");
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Collector {

    private final List<FinishedSpan> spans = new CopyOnWriteArrayList<>();

    @Bean
    SpanReporter spanReporter() {
      return spans::add;
    }

  }

}
