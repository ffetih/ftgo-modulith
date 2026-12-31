package io.github.ffetih.ftgo.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.Principal;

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
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<PaymentResponse> get(@PathVariable("reference") long reference, Principal user) {
    return ResponseEntity.of(repository.findByReference(reference)
        .filter(payment -> payment.getPayerId().equals(user.getName()))
        .map(PaymentResponse::of));
  }

  /**
   * The bank sends the browser of the consumer here. Anybody can open this address, so it proves nothing and tells
   * little. It is only a good moment to ask the provider, and the answer comes a moment later.
   */
  @GetMapping("/return")
  ResponseEntity<Answer> comeBack(@RequestParam("payment_intent") String chargeId) {
    results.askAgain(chargeId);
    return ResponseEntity.of(repository.findByChargeId(chargeId).map(payment -> new Answer(payment.getState())));
  }

  record Answer(PaymentState state) {
  }

  record PaymentResponse(long reference, PaymentState state, BigDecimal amount, String confirmationUrl) {

    static PaymentResponse of(Payment payment) {
      var url = payment.getState() == PaymentState.NEEDS_CONFIRMATION ? payment.getConfirmationUrl() : null;
      return new PaymentResponse(payment.getReference(), payment.getState(), payment.getAmount().amount(), url);
    }

  }

}
