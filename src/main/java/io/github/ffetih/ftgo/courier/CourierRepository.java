package io.github.ffetih.ftgo.courier;

import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

interface CourierRepository extends CrudRepository<Courier, Long> {

  Optional<Courier> findByUserId(String userId);

  Optional<Courier> findFirstByStateOrderByFreeSince(CourierState state);

}
