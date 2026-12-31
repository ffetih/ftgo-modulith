package io.github.ffetih.ftgo.order;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

interface OrderRepository extends CrudRepository<Order, Long> {

  /** Reads the lines in the same query. */
  @Override
  @EntityGraph(attributePaths = "lines")
  Optional<Order> findById(Long id);

  /** Only the ids, because the database cannot count orders when it also reads their lines. */
  @Query("select o.id from Order o where o.consumerId = :consumerId order by o.id desc")
  List<Long> newestOfConsumer(@Param("consumerId") long consumerId, Limit limit);

  @Query("""
      select o.id from Order o
      where o.restaurantId = :restaurantId and o.state not in :hidden
      order by o.id desc""")
  List<Long> newestOfRestaurant(@Param("restaurantId") long restaurantId,
      @Param("hidden") Collection<OrderState> hidden, Limit limit);

  @EntityGraph(attributePaths = "lines")
  List<Order> findByIdInOrderByIdDesc(Collection<Long> ids);

  /** Without the lines. */
  List<Order> findByIdIn(Collection<Long> ids);

}
