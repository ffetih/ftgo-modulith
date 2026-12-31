package io.github.ffetih.ftgo.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.ffetih.ftgo.shared.Money;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/**
 * Payments with <a href="https://docs.stripe.com/api/payment_intents">Stripe</a>. Our charge is their PaymentIntent.
 *
 * <p>One PaymentIntent succeeds at most once, and it knows its own state. So we ask for the state first and do not need
 * an idempotency key. A key would also not be enough: Stripe forgets it after a day, and repeats an error 500 for it.
 */
class StripePaymentProvider implements PaymentProvider {

  private final RestClient http;

  private final String currency;

  StripePaymentProvider(StripeProperties properties, RestClient.Builder http) {
    if (!properties.secretKey().contains("_test_")) {
      throw new IllegalArgumentException("This project is an example, it works only with a test key of Stripe");
    }
    this.currency = properties.currency();
    this.http = http
        .baseUrl(properties.baseUrl())
        .defaultHeaders(headers -> headers.setBearerAuth(properties.secretKey()))
        // the answers keep this form, also when Stripe changes them in a later version
        .defaultHeader("Stripe-Version", "2026-12-16.endive")
        .build();
  }

  @Override
  public String open(String paymentId, Money amount) {
    return post("/v1/payment_intents", Map.of(
        // Stripe counts in cents
        "amount", String.valueOf(amount.amount().movePointRight(2).longValueExact()),
        "currency", currency,
        "payment_method_types[]", "card",
        "metadata[payment_id]", paymentId)).id();
  }

  @Override
  public boolean charge(String chargeId, String cardToken) {
    var intent = http.get().uri("/v1/payment_intents/{id}", chargeId).retrieve().body(PaymentIntent.class);
    if (intent.isDecided()) {
      return intent.isPaid();
    }
    try {
      intent = post("/v1/payment_intents/" + chargeId + "/confirm", Map.of(
          "payment_method", cardToken,
          // the consumer is not here any more, so nobody can answer the questions of the bank
          "error_on_requires_action", "true"));
    } catch (RestClientResponseException e) {
      if (isDeclined(e)) {
        return false;
      }
      throw e;
    }
    if (!intent.isDecided()) {
      throw new IllegalStateException("Payment " + chargeId + " is still " + intent.status());
    }
    return intent.isPaid();
  }

  @Override
  public void refund(String chargeId) {
    try {
      post("/v1/refunds", Map.of("payment_intent", chargeId));
    } catch (RestClientResponseException e) {
      // an earlier call has done it, and only its answer was lost
      if (!"charge_already_refunded".equals(error(e).code())) {
        throw e;
      }
    }
  }

  private PaymentIntent post(String path, Map<String, String> fields) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    fields.forEach(form::add);
    return http.post().uri(path)
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .body(form)
        .retrieve()
        .body(PaymentIntent.class);
  }

  /** 402 is a no of the bank. A card that Stripe does not know is also a no, asking again would not help. */
  private static boolean isDeclined(RestClientResponseException e) {
    return e.getStatusCode().value() == 402
        || e.getStatusCode().is4xxClientError() && "payment_method".equals(error(e).param());
  }

  private static StripeError error(RestClientResponseException e) {
    var body = e.getResponseBodyAs(ErrorBody.class);
    return body == null || body.error() == null ? new StripeError(null, null) : body.error();
  }

  record PaymentIntent(String id, String status, @JsonProperty("last_payment_error") StripeError lastPaymentError) {

    /** Without an error, "requires_payment_method" is only how it starts. */
    boolean isDecided() {
      return isPaid() || status.equals("canceled")
          || status.equals("requires_payment_method") && lastPaymentError != null;
    }

    boolean isPaid() {
      return status.equals("succeeded");
    }

  }

  record ErrorBody(StripeError error) {
  }

  record StripeError(String code, String param) {
  }

}
