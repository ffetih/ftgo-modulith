package io.github.ffetih.ftgo.restaurant;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.CrudRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

interface RestaurantRepository extends CrudRepository<Restaurant, Long> {

  /** Reads the menu in the same query, because nobody needs a restaurant without it. */
  @Override
  @EntityGraph(attributePaths = "menu")
  Optional<Restaurant> findById(Long id);

  /** Without the menus. */
  List<Restaurant> findTop100ByOrderByNameAscIdAsc();

  @EntityGraph(attributePaths = "menu")
  List<Restaurant> findByManagerIdOrderById(String managerId);

  long countByManagerIdAndContactCodeAtAfter(String managerId, Instant time);

}
