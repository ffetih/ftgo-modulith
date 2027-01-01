package io.github.ffetih.ftgo.payment;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.security.Principal;

@RestController
@RequestMapping("/payments")
class PaymentController {

  private final PaymentRepository repository;

  private final PaymentResults results;

  private final String nextPage;

  PaymentController(PaymentRepository repository, PaymentResults results,
      @Value("${ftgo.after-confirmation}") String nextPage) {
    this.repository = repository;
    this.results = results;
    this.nextPage = nextPage;
  }

  @Operation(summary = "What became of my payment")
  @GetMapping("/{reference}")
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<PaymentResponse> get(@PathVariable("reference") long reference, Principal user) {
    return ResponseEntity.of(repository.findByReference(reference)
        .filter(payment -> payment.getPayerId().equals(user.getName()))
        .map(PaymentResponse::of));
  }

  /**
   * The bank sends the browser of the consumer here. Anybody can open this address, so it proves nothing. It is only a
   * good moment to ask the provider. Then the browser goes on to a page that knows who is allowed to see what.
   */
  @Operation(summary = "The way back from the bank, for the browser")
  @GetMapping("/return")
  ResponseEntity<Void> comeBack(@RequestParam("payment_intent") String chargeId) {
    results.askAgain(chargeId);
    return repository.findByChargeId(chargeId)
        .map(payment -> UriComponentsBuilder.fromUriString(nextPage).build(payment.getReference()))
        .map(page -> ResponseEntity.status(HttpStatus.SEE_OTHER).location(page).<Void>build())
        .orElse(ResponseEntity.notFound().build());
  }

  record PaymentResponse(long reference, PaymentState state, BigDecimal amount, String confirmationUrl) {

    static PaymentResponse of(Payment payment) {
      var url = payment.getState() == PaymentState.NEEDS_CONFIRMATION ? payment.getConfirmationUrl() : null;
      return new PaymentResponse(payment.getReference(), payment.getState(), payment.getAmount().amount(), url);
    }

  }

}
