package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import io.github.ffetih.ftgo.shared.Address;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/** Every method is one transaction, also over the modules that it asks. */
@Service
@Transactional
class OrderService {

  private final OrderRepository repository;

  private final Consumers consumers;

  private final Restaurants restaurants;

  OrderService(OrderRepository repository, Consumers consumers, Restaurants restaurants) {
    this.repository = repository;
    this.consumers = consumers;
    this.restaurants = restaurants;
  }

  public Order place(long consumerId, long restaurantId, Address deliveryAddress, List<Item> items) {
    var restaurant = restaurants.get(restaurantId);
    // the price comes from the menu, never from the request
    var lines = items.stream().map(item -> {
      var menuItem = restaurant.item(item.menuItemId());
      return new OrderLine(menuItem.id(), menuItem.name(), menuItem.price(), item.quantity());
    }).toList();

    var order = new Order(consumerId, restaurantId, deliveryAddress, lines, Instant.now());
    consumers.checkOrder(consumerId, order.getTotal());
    return repository.save(order);
  }

  @Transactional(readOnly = true)
  public Order get(long orderId) {
    return repository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
  }

  public Order accept(long orderId, Instant readyBy) {
    return change(orderId, order -> order.accept(readyBy));
  }

  public Order startPreparing(long orderId) {
    return change(orderId, Order::startPreparing);
  }

  public Order finishPreparing(long orderId) {
    return change(orderId, Order::finishPreparing);
  }

  public Order cancel(long orderId) {
    return change(orderId, Order::cancel);
  }

  private Order change(long orderId, Consumer<Order> action) {
    var order = get(orderId);
    action.accept(order);
    return order;
  }

  /** What the consumer wants, and how many. */
  record Item(String menuItemId, int quantity) {
  }

}
