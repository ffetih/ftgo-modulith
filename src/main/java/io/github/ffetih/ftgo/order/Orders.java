package io.github.ffetih.ftgo.order;

import org.springframework.stereotype.Service;

/** What the other modules may ask about orders. */
@Service
public class Orders {

  private final OrderRepository repository;

  Orders(OrderRepository repository) {
    this.repository = repository;
  }

  public OrderState stateOf(long orderId) {
    return repository.findById(orderId)
        .orElseThrow(() -> new OrderNotFoundException(orderId))
        .getState();
  }

}
