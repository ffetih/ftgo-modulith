package io.github.ffetih.ftgo.restaurant;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

interface RestaurantRepository extends CrudRepository<Restaurant, Long> {

  /** Reads the menu in the same query, because nobody needs a restaurant without it. */
  @Override
  @EntityGraph(attributePaths = "menu")
  Optional<Restaurant> findById(Long id);

}
