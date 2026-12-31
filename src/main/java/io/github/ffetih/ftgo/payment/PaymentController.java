package io.github.ffetih.ftgo.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/payments")
class PaymentController {

  private final PaymentRepository repository;

  private final PaymentResults results;

  PaymentController(PaymentRepository repository, PaymentResults results) {
    this.repository = repository;
    this.results = results;
  }

  @GetMapping("/{reference}")
  ResponseEntity<PaymentResponse> get(@PathVariable("reference") long reference) {
    return ResponseEntity.of(repository.findByReference(reference).map(PaymentResponse::of));
  }

  /**
   * The bank sends the browser of the consumer here. Anybody can open this address, so it proves nothing. It is only a
   * good moment to ask the provider, and the answer comes a moment later.
   */
  @GetMapping("/return")
  ResponseEntity<PaymentResponse> comeBack(@RequestParam("payment_intent") String chargeId) {
    results.askAgain(chargeId);
    return ResponseEntity.of(repository.findByChargeId(chargeId).map(PaymentResponse::of));
  }

  record PaymentResponse(long reference, PaymentState state, BigDecimal amount, String confirmationUrl) {

    static PaymentResponse of(Payment payment) {
      var url = payment.getState() == PaymentState.NEEDS_CONFIRMATION ? payment.getConfirmationUrl() : null;
      return new PaymentResponse(payment.getReference(), payment.getState(), payment.getAmount().amount(), url);
    }

  }

}
