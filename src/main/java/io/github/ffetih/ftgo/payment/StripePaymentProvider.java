package io.github.ffetih.ftgo.payment;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.ffetih.ftgo.payment.ChargeResult.Outcome;
import io.github.ffetih.ftgo.shared.Money;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;
import java.util.Optional;

/**
 * Payments with <a href="https://docs.stripe.com/api/payment_intents">Stripe</a>. Our charge is their PaymentIntent.
 *
 * <p>One PaymentIntent succeeds at most once, and it knows its own state. So we ask for the state first and do not need
 * an idempotency key. A key would also not be enough: Stripe forgets it after a day, and repeats an error 500 for it.
 */
class StripePaymentProvider implements PaymentProvider {

  private final RestClient http;

  private final String currency;

  private final String returnUrl;

  StripePaymentProvider(StripeProperties properties, RestClient.Builder http) {
    if (!properties.secretKey().contains("_test_")) {
      throw new IllegalArgumentException("This project is an example, it works only with a test key of Stripe");
    }
    this.currency = properties.currency();
    this.returnUrl = properties.returnUrl();
    this.http = http
        .baseUrl(properties.baseUrl())
        .defaultHeaders(headers -> headers.setBearerAuth(properties.secretKey()))
        // the answers keep this form, also when Stripe changes them in a later version
        .defaultHeader("Stripe-Version", "2026-12-16.endive")
        .build();
  }

  @Override
  public String open(String paymentId, Money amount) {
    try {
      return post(Map.of(
          // Stripe counts in cents
          "amount", String.valueOf(amount.amount().movePointRight(2).longValueExact()),
          "currency", currency,
          "payment_method_types[]", "card",
          "metadata[payment_id]", paymentId), "/v1/payment_intents").id();
    } catch (RestClientResponseException e) {
      throw refusedOrUnknown(e);
    }
  }

  @Override
  public ChargeResult charge(String chargeId, String cardToken) {
    var before = get(chargeId).toResult();
    if (before.isPresent()) {
      return before.get();
    }
    try {
      return post(Map.of(
          "payment_method", cardToken,
          // Stripe adds "payment_intent" with our charge id to this address
          "return_url", returnUrl), "/v1/payment_intents/{id}/confirm", chargeId).requireResult();
    } catch (RestClientResponseException e) {
      if (isDeclined(e)) {
        return ChargeResult.NOT_PAID;
      }
      throw e;
    }
  }

  @Override
  public ChargeResult close(String chargeId) {
    var before = get(chargeId).toResult();
    if (before.isPresent() && before.get().outcome() != Outcome.NEEDS_CONFIRMATION) {
      return before.get();
    }
    // an error here can mean that the consumer was faster, then the next try finds it above
    return post(Map.of(), "/v1/payment_intents/{id}/cancel", chargeId).requireResult();
  }

  @Override
  public void refund(String chargeId) {
    try {
      post(Map.of("payment_intent", chargeId), "/v1/refunds");
    } catch (RestClientResponseException e) {
      // an earlier call has done it, and only its answer was lost
      if (!"charge_already_refunded".equals(error(e).code())) {
        throw refusedOrUnknown(e);
      }
    }
  }

  /** 400 means that the request itself is not possible. With every other answer, a later try can work. */
  private static RuntimeException refusedOrUnknown(RestClientResponseException e) {
    return e.getStatusCode().value() == 400 ? new PaymentRefusedException(error(e).code(), e) : e;
  }

  private PaymentIntent get(String chargeId) {
    return http.get().uri("/v1/payment_intents/{id}", chargeId).retrieve().body(PaymentIntent.class);
  }

  /** The id comes into the path here and not before, or every payment would have its own name in the traces. */
  private PaymentIntent post(Map<String, String> fields, String path, Object... ids) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    fields.forEach(form::add);
    return http.post().uri(path, ids)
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

  record PaymentIntent(
      String id,
      String status,
      @JsonProperty("last_payment_error") StripeError lastPaymentError,
      @JsonProperty("next_action") NextAction nextAction) {

    /** Empty when nothing has been tried yet, or when Stripe is still working on it. */
    Optional<ChargeResult> toResult() {
      return switch (status) {
        case "succeeded" -> Optional.of(ChargeResult.PAID);
        case "canceled" -> Optional.of(ChargeResult.NOT_PAID);
        case "requires_action" -> Optional.ofNullable(nextAction)
            .map(NextAction::redirectToUrl)
            .map(redirect -> ChargeResult.needsConfirmation(redirect.url()));
        // without an error, this is only how it starts
        case "requires_payment_method" -> Optional.ofNullable(lastPaymentError).map(error -> ChargeResult.NOT_PAID);
        default -> Optional.empty();
      };
    }

    ChargeResult requireResult() {
      return toResult().orElseThrow(() -> new IllegalStateException("Payment " + id + " is still " + status));
    }

  }

  record NextAction(@JsonProperty("redirect_to_url") Redirect redirectToUrl) {
  }

  record Redirect(String url) {
  }

  record ErrorBody(StripeError error) {
  }

  record StripeError(String code, String param) {
  }

}
