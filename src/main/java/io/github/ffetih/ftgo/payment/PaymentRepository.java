package io.github.ffetih.ftgo.payment;

import org.springframework.data.repository.CrudRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PaymentRepository extends CrudRepository<Payment, UUID> {

  Optional<Payment> findByReference(long reference);

  Optional<Payment> findByChargeId(String chargeId);

  List<Payment> findByStateAndConfirmByBefore(PaymentState state, Instant time);

}
