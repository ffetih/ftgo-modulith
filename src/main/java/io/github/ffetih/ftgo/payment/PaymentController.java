package io.github.ffetih.ftgo.payment;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/payments")
class PaymentController {

  private final PaymentRepository repository;

  PaymentController(PaymentRepository repository) {
    this.repository = repository;
  }

  @GetMapping("/{reference}")
  ResponseEntity<PaymentResponse> get(@PathVariable("reference") long reference) {
    return ResponseEntity.of(repository.findByReference(reference)
        .map(payment -> new PaymentResponse(reference, payment.getState(), payment.getAmount().amount())));
  }

  record PaymentResponse(long reference, PaymentState state, BigDecimal amount) {
  }

}
