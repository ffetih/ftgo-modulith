package io.github.ffetih.ftgo.order;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

interface OrderRepository extends CrudRepository<Order, Long> {

  /** Reads the lines in the same query. */
  @Override
  @EntityGraph(attributePaths = "lines")
  Optional<Order> findById(Long id);

}
