package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The module with a real server, a fake of Stripe, and a consumer with a browser. */
@ApplicationModuleTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestDatabase.class)
class ThreeDSecureTests {

  private static final FakeStripe STRIPE = FakeStripe.start();

  private static final Instant TOO_LATE = Instant.now().plus(PaymentResults.TIME_TO_CONFIRM).plusSeconds(600);

  private final HttpClient browser = HttpClient.newHttpClient();

  @LocalServerPort
  private int port;

  @Autowired
  private Payments payments;

  @Autowired
  private PaymentResults results;

  @Autowired
  private PaymentRepository repository;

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

  @BeforeEach
  void startWithNothing() {
    repository.deleteAll();
    STRIPE.sendWebhooksTo(webhookUrl());
  }

  @Test
  void isPaidWhenTheConsumerSaysYes() throws Exception {
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    open(payment.getConfirmationUrl() + "/yes");

    waitForState(PaymentState.PAID);
  }

  @Test
  void isDeclinedWhenTheConsumerSaysNo() throws Exception {
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    open(payment.getConfirmationUrl() + "/no");

    waitForState(PaymentState.DECLINED);
  }

  @Test
  void isDeclinedWhenTheBankSaysNoAfterwards() throws Exception {
    var payment = paymentThatWaits("pm_card_threeDSecureRequiredChargeDeclined");

    open(payment.getConfirmationUrl() + "/yes");

    waitForState(PaymentState.DECLINED);
  }

  @Test
  void isPaidWhenTheWebhookIsLostButTheConsumerComesBack() throws Exception {
    STRIPE.sendWebhooksTo(null);
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    var answer = open(payment.getConfirmationUrl() + "/yes");
    var back = URI.create(answer.headers().firstValue("Location").orElseThrow());
    assertThat(stateNow()).isEqualTo(PaymentState.NEEDS_CONFIRMATION);
    var next = open("http://localhost:" + port + back.getPath() + "?" + back.getQuery());
    assertThat(next.statusCode()).isEqualTo(303);
    assertThat(next.headers().firstValue("Location")).hasValue("/track.html?order=1");

    waitForState(PaymentState.PAID);
  }

  @Test
  void isPaidWhenNobodyTellsUs() throws Exception {
    STRIPE.sendWebhooksTo(null);
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    // the consumer says yes and closes the browser
    open(payment.getConfirmationUrl() + "/yes");
    results.expire(TOO_LATE);

    waitForState(PaymentState.PAID);
  }

  @Test
  void isDeclinedWhenNobodyConfirms() {
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    results.expire(Instant.now());
    assertThat(stateNow()).as("still has time").isEqualTo(PaymentState.NEEDS_CONFIRMATION);
    results.expire(TOO_LATE);

    waitForState(PaymentState.DECLINED);
    assertThat(STRIPE.intent(payment.getChargeId()).status).isEqualTo("canceled");
  }

  @Test
  void takesNoMoneyAfterTheCancel() throws Exception {
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");

    payments.cancel(1);
    waitForState(PaymentState.CANCELLED);
    open(payment.getConfirmationUrl() + "/yes");

    assertThat(STRIPE.intent(payment.getChargeId()).status).isEqualTo("canceled");
  }

  @Test
  void doesNotBelieveWhatAWebhookSays() throws Exception {
    var payment = paymentThatWaits("pm_card_threeDSecure2Required");
    var body = """
        {"type": "payment_intent.succeeded", "data": {"object": {"id": "%s", "status": "succeeded"}}}"""
        .formatted(payment.getChargeId());
    var time = String.valueOf(Instant.now().getEpochSecond());
    var signature = StripeSignature.sign(time, body.getBytes(StandardCharsets.UTF_8), FakeStripe.WEBHOOK_SECRET);
    var request = HttpRequest.newBuilder(URI.create(webhookUrl()))
        .header("Content-Type", "application/json")
        .header("Stripe-Signature", "t=" + time + ",v1=" + signature)
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build();

    assertThat(browser.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);

    // the signature is good, but Stripe itself says that the consumer has not confirmed
    await().during(Duration.ofSeconds(1)).untilAsserted(
        () -> assertThat(stateNow()).isEqualTo(PaymentState.NEEDS_CONFIRMATION));
  }

  @Test
  void refusesAWebhookThatIsNotFromStripe() throws Exception {
    var request = HttpRequest.newBuilder(URI.create(webhookUrl()))
        .header("Content-Type", "application/json")
        .header("Stripe-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64))
        .POST(HttpRequest.BodyPublishers.ofString("{\"type\": \"payment_intent.succeeded\"}"))
        .build();

    assertThat(browser.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(400);
  }

  private Payment paymentThatWaits(String card) {
    payments.request(1, Money.of("21.50"), card, "ada");
    waitForState(PaymentState.NEEDS_CONFIRMATION);
    return repository.findByReference(1).orElseThrow();
  }

  private void waitForState(PaymentState state) {
    await().untilAsserted(() -> assertThat(stateNow()).isEqualTo(state));
  }

  private PaymentState stateNow() {
    return repository.findByReference(1).orElseThrow().getState();
  }

  private String webhookUrl() {
    return "http://localhost:" + port + "/payments/webhooks/stripe";
  }

  private HttpResponse<String> open(String url) throws IOException, InterruptedException {
    return browser.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString());
  }

}
