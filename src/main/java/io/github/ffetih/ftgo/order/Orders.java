package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** What the other modules may ask about orders. */
@Service
public class Orders {

  private final OrderRepository repository;

  private final Consumers consumers;

  private final Restaurants restaurants;

  Orders(OrderRepository repository, Consumers consumers, Restaurants restaurants) {
    this.repository = repository;
    this.consumers = consumers;
    this.restaurants = restaurants;
  }

  /** The consumer may see his order, and the restaurant when it is paid. Nobody else. */
  public boolean isVisibleTo(long orderId, String userId) {
    return repository.findById(orderId)
        .filter(order -> consumers.isUser(order.getConsumerId(), userId)
            || order.isForTheRestaurant() && restaurants.isManager(order.getRestaurantId(), userId))
        .isPresent();
  }

  /** The same for many orders at once: which of them may this user see? */
  public Set<Long> visibleTo(Collection<Long> orderIds, String userId) {
    var consumerId = consumers.findIdOf(userId);
    var restaurantIds = restaurants.idsOf(userId);
    return repository.findByIdIn(orderIds).stream()
        .filter(order -> consumerId.filter(id -> id == order.getConsumerId()).isPresent()
            || order.isForTheRestaurant() && restaurantIds.contains(order.getRestaurantId()))
        .map(Order::getId)
        .collect(Collectors.toSet());
  }

  /** The restaurant of an order, but only for the consumer who has ordered. */
  public Optional<Long> restaurantOfMyOrder(long orderId, String userId) {
    return repository.findById(orderId)
        .filter(order -> consumers.isUser(order.getConsumerId(), userId))
        .map(Order::getRestaurantId);
  }

  public OrderState stateOf(long orderId) {
    return repository.findById(orderId)
        .orElseThrow(() -> new OrderNotFoundException(orderId))
        .getState();
  }

}
