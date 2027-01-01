package io.github.ffetih.ftgo.payment;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

/**
 * Stripe calls this when something happens with a payment. The message can come twice, late, or in the wrong order. So
 * we take only the id from it, and then ask Stripe for the state.
 */
@RestController
class StripeWebhookController {

  private final PaymentResults results;

  private final StripeProperties stripe;

  private final JsonMapper json;

  StripeWebhookController(PaymentResults results, StripeProperties stripe, JsonMapper json) {
    this.results = results;
    this.stripe = stripe;
    this.json = json;
  }

  /** The body is read as bytes, because the signature is only right for exactly these bytes. */
  @Operation(summary = "Stripe tells us that something has changed")
  @PostMapping("/payments/webhooks/stripe")
  ResponseEntity<Void> receive(
      @RequestBody byte[] body,
      @RequestHeader(name = "Stripe-Signature", required = false) String signature) {
    if (!StripeSignature.isValid(body, signature, stripe.webhookSecret(), Instant.now())) {
      return ResponseEntity.badRequest().build();
    }
    var event = json.readValue(body, Event.class);
    if (event.type() != null && event.type().startsWith("payment_intent.")) {
      results.askAgain(event.data().object().id());
    }
    return ResponseEntity.ok().build();
  }

  record Event(String type, Data data) {
  }

  record Data(PaymentIntent object) {
  }

  record PaymentIntent(String id) {
  }

}
