package io.github.ffetih.ftgo.payment;

import org.springframework.data.repository.CrudRepository;

import java.util.Optional;
import java.util.UUID;

interface PaymentRepository extends CrudRepository<Payment, UUID> {

  Optional<Payment> findByReference(long reference);

}
