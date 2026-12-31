package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import io.github.ffetih.ftgo.shared.Address;
import org.springframework.context.ApplicationEventPublisher;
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

  private final ApplicationEventPublisher events;

  OrderService(OrderRepository repository, Consumers consumers, Restaurants restaurants,
      ApplicationEventPublisher events) {
    this.repository = repository;
    this.consumers = consumers;
    this.restaurants = restaurants;
    this.events = events;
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
    var order = change(orderId, it -> it.accept(readyBy));
    var restaurant = restaurants.get(order.getRestaurantId());
    events.publishEvent(new OrderAccepted(orderId, restaurant.name(), restaurant.address(),
        order.getDeliveryAddress(), readyBy));
    return order;
  }

  public Order startPreparing(long orderId) {
    return change(orderId, Order::startPreparing);
  }

  public Order finishPreparing(long orderId) {
    return change(orderId, Order::finishPreparing);
  }

  public Order cancel(long orderId) {
    var order = change(orderId, Order::cancel);
    events.publishEvent(new OrderCancelled(orderId));
    return order;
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
