package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import org.springframework.stereotype.Service;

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

  /** The consumer and the restaurant of an order may see it, nobody else. */
  public boolean isVisibleTo(long orderId, String userId) {
    return repository.findById(orderId)
        .filter(order -> consumers.isUser(order.getConsumerId(), userId)
            || restaurants.isManager(order.getRestaurantId(), userId))
        .isPresent();
  }

  public OrderState stateOf(long orderId) {
    return repository.findById(orderId)
        .orElseThrow(() -> new OrderNotFoundException(orderId))
        .getState();
  }

}
