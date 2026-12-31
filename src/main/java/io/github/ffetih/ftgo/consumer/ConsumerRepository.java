package io.github.ffetih.ftgo.consumer;

import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

interface ConsumerRepository extends CrudRepository<Consumer, Long> {

  Optional<Consumer> findByUserId(String userId);

}
