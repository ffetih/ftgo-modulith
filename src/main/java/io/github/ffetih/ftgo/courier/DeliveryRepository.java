package io.github.ffetih.ftgo.courier;

import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

interface DeliveryRepository extends CrudRepository<Delivery, Long> {

  Optional<Delivery> findFirstByStateOrderByReadyBy(DeliveryState state);

}
