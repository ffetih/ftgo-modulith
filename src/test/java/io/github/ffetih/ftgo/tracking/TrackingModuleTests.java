package io.github.ffetih.ftgo.tracking;

import io.github.ffetih.ftgo.FakeIdentityProvider;
import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.courier.DeliveryArrived;
import io.github.ffetih.ftgo.courier.DeliveryPickedUp;
import io.github.ffetih.ftgo.order.OrderCancelled;
import io.github.ffetih.ftgo.order.OrderReceived;
import io.github.ffetih.ftgo.order.Orders;
import io.github.ffetih.ftgo.payment.PaymentCancelled;
import io.github.ffetih.ftgo.payment.PaymentReceived;
import io.github.ffetih.ftgo.payment.PaymentRefundRefused;
import io.github.ffetih.ftgo.payment.PaymentRefunded;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/** Starts only this module. The test says what the other modules would say. */
@ApplicationModuleTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestDatabase.class)
class TrackingModuleTests {

  private static final Instant START = Instant.parse("2027-01-01T18:00:00Z");

  private static final FakeIdentityProvider ISSUER = FakeIdentityProvider.start(0);

  private final HttpClient http = HttpClient.newHttpClient();

  @MockitoBean
  private Orders orders;

  @LocalServerPort
  private int port;

  @Autowired
  private TrackingRepository repository;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private TransactionTemplate transaction;

  @DynamicPropertySource
  static void useTheFake(DynamicPropertyRegistry registry) {
    registry.add("ftgo.login.issuer", ISSUER::issuer);
  }

  @AfterAll
  static void stop() {
    ISSUER.close();
  }

  @BeforeEach
  void startWithNothing() {
    when(orders.isVisibleTo(1, "ada")).thenReturn(true);
    jdbc.sql("delete from tracking.steps").update();
  }

  @Test
  void tellsTheStoryInTheRightOrder() {
    publish(new PaymentReceived(1, START.plusSeconds(5)));
    waitForSteps(1, Step.PAID);

    publish(new OrderReceived(1, 7, "Ocakbasi", Money.of("21.50"), START));

    waitForSteps(1, Step.RECEIVED, Step.PAID);
  }

  @Test
  void knowsEveryStepOnlyOnce() {
    assertThat(repository.add(1, Step.RECEIVED, "Ocakbasi", START)).isTrue();
    assertThat(repository.add(1, Step.RECEIVED, "Ocakbasi", START)).isFalse();

    waitForSteps(1, Step.RECEIVED);
  }

  @Test
  void waitsForTheMoneyAfterACancel() {
    publish(new PaymentReceived(1, START));
    publish(new OrderCancelled(1, START.plusSeconds(5)));
    waitForSteps(1, Step.PAID, Step.CANCELLED);
    assertThat(repository.find(1).finished()).isFalse();

    publish(new PaymentRefunded(1, START.plusSeconds(6)));
    waitForSteps(1, Step.PAID, Step.CANCELLED, Step.MONEY_BACK);
    assertThat(repository.find(1).finished()).isTrue();
  }

  @Test
  void waitsForTheMoneyAlsoWhenItComesAfterTheCancel() throws Exception {
    var pictures = new CopyOnWriteArrayList<String>();
    var stream = listen(1, pictures);
    await().untilAsserted(() -> assertThat(pictures).hasSize(1));
    publish(new OrderCancelled(1, START));
    await().untilAsserted(() -> assertThat(pictures.getLast()).contains("CANCELLED", "\"finished\":false"));

    publish(new PaymentRefunded(1, START.plusSeconds(1)));

    stream.get(10, TimeUnit.SECONDS);
    assertThat(pictures.getLast()).contains("MONEY_BACK", "\"finished\":true");
  }

  @Test
  void endsACancelAlsoWhenTheMoneyDoesNotComeBack() {
    publish(new PaymentReceived(1, START));
    publish(new OrderCancelled(1, START.plusSeconds(5)));
    publish(new PaymentRefundRefused(1, START.plusSeconds(6)));

    waitForSteps(1, Step.PAID, Step.CANCELLED, Step.MONEY_NOT_BACK);
    assertThat(repository.find(1).finished()).isTrue();
  }

  @Test
  void waitsForAnEarlierStepThatComesLate() throws Exception {
    repository.add(1, Step.RECEIVED, "Ocakbasi", START);
    addWayToTheCourier();
    var pictures = new CopyOnWriteArrayList<String>();
    var stream = listen(1, pictures);
    await().untilAsserted(() -> assertThat(pictures).hasSize(1));

    publish(new DeliveryArrived(1, START.plusSeconds(1800)));
    await().untilAsserted(() -> assertThat(pictures.getLast()).contains("DELIVERED", "\"finished\":false"));
    publish(new DeliveryPickedUp(1, START.plusSeconds(1700)));

    stream.get(10, TimeUnit.SECONDS);
    assertThat(pictures.getLast()).containsSubsequence("\"finished\":true", "ON_THE_WAY", "DELIVERED");
  }

  @Test
  void endsACancelWithoutMoney() {
    publish(new OrderCancelled(1, START));
    publish(new PaymentCancelled(1, START.plusSeconds(1)));

    waitForSteps(1, Step.CANCELLED, Step.NOTHING_PAID);
    assertThat(repository.find(1).finished()).isTrue();
  }

  @Test
  void tellsTheBrowserAtOnce() throws Exception {
    var pictures = new CopyOnWriteArrayList<String>();
    var stream = listen(1, pictures);
    await().untilAsserted(() -> assertThat(pictures).hasSize(1));
    assertThat(pictures.getFirst()).contains("\"steps\":[]");

    publish(new OrderReceived(1, 7, "Ocakbasi", Money.of("21.50"), START));
    await().untilAsserted(() -> assertThat(pictures.getLast()).contains("Ocakbasi"));

    // another order is not our business
    publish(new OrderReceived(2, 8, "Pizzeria", Money.of("9.00"), START));
    waitForSteps(2, Step.RECEIVED);

    addWayToTheCourier();
    publish(new DeliveryPickedUp(1, START.plusSeconds(1700)));
    publish(new DeliveryArrived(1, START.plusSeconds(1800)));

    // the stream ends when the story ends, and the last picture has all of it
    stream.get(10, TimeUnit.SECONDS);
    assertThat(pictures.getLast()).contains("Ocakbasi", "DELIVERED", "\"finished\":true");
    assertThat(pictures).noneMatch(picture -> picture.contains("Pizzeria"));
  }

  @Test
  void tellsEverythingToABrowserThatComesLate() throws Exception {
    publish(new OrderReceived(1, 7, "Ocakbasi", Money.of("21.50"), START));
    addWayToTheCourier();
    publish(new DeliveryPickedUp(1, START.plusSeconds(1700)));
    publish(new DeliveryArrived(1, START.plusSeconds(1800)));
    await().untilAsserted(() -> assertThat(repository.find(1).finished()).isTrue());

    var pictures = new CopyOnWriteArrayList<String>();
    listen(1, pictures).get(10, TimeUnit.SECONDS);

    assertThat(pictures).hasSize(1);
    assertThat(pictures.getFirst()).contains("Ocakbasi", "DELIVERED");
  }

  @Test
  void tellsManyStoriesAtOnce() throws Exception {
    when(orders.visibleTo(List.of(1L, 2L, 3L), "ada")).thenReturn(Set.of(1L, 2L));
    repository.add(1, Step.PAID, null, START.plusSeconds(5));
    repository.add(1, Step.RECEIVED, "Ocakbasi", START);
    repository.add(3, Step.RECEIVED, "Pizzeria", START);

    var answer = http.send(request("/tracking?order=1&order=2&order=3", "ada"), HttpResponse.BodyHandlers.ofString());

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.body())
        .startsWith("[{\"orderId\":2,\"finished\":false,\"steps\":[]},{\"orderId\":1,")
        .containsSubsequence("RECEIVED", "PAID")
        .doesNotContain("Pizzeria");
  }

  @Test
  void tellsNothingToOthers() throws Exception {
    for (var path : List.of("/tracking/1", "/tracking/1/stream")) {
      assertThat(http.send(request(path, "somebody else"), HttpResponse.BodyHandlers.discarding()).statusCode())
          .as(path)
          .isEqualTo(404);
    }
  }

  /** From the money to the food that waits for its courier. */
  private void addWayToTheCourier() {
    var steps = List.of(Step.PAID, Step.ACCEPTED, Step.COURIER_FOUND, Step.PREPARING, Step.READY);
    steps.forEach(step -> repository.add(1, step, null, START.plusSeconds(60L * (steps.indexOf(step) + 1))));
  }

  private CompletableFuture<Void> listen(long orderId, List<String> pictures) {
    return http.sendAsync(request("/tracking/" + orderId + "/stream", "ada"), HttpResponse.BodyHandlers.ofLines())
        .thenAcceptAsync(response -> response.body()
            .filter(line -> line.startsWith("data:"))
            .forEach(pictures::add));
  }

  private HttpRequest request(String path, String userId) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Authorization", "Bearer " + ISSUER.token("consumer", userId))
        .build();
  }

  private void publish(Object event) {
    transaction.executeWithoutResult(status -> events.publishEvent(event));
  }

  private void waitForSteps(long orderId, Step... steps) {
    await().untilAsserted(() -> assertThat(repository.find(orderId).steps())
        .extracting(Tracking.Entry::step)
        .containsExactly(steps));
  }

}
