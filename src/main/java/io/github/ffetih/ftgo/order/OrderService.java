package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.payment.Payments;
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

  private final Payments payments;

  private final ApplicationEventPublisher events;

  OrderService(OrderRepository repository, Consumers consumers, Restaurants restaurants, Payments payments,
      ApplicationEventPublisher events) {
    this.repository = repository;
    this.consumers = consumers;
    this.restaurants = restaurants;
    this.payments = payments;
    this.events = events;
  }

  public Order place(long consumerId, long restaurantId, Address deliveryAddress, List<Item> items, String cardToken) {
    var restaurant = restaurants.get(restaurantId);
    // the price comes from the menu, never from the request
    var lines = items.stream().map(item -> {
      var menuItem = restaurant.item(item.menuItemId());
      return new OrderLine(menuItem.id(), menuItem.name(), menuItem.price(), item.quantity());
    }).toList();

    var order = new Order(consumerId, restaurantId, deliveryAddress, lines, Instant.now());
    consumers.checkOrder(consumerId, order.getTotal());
    repository.save(order);
    payments.request(order.getId(), order.getTotal(), cardToken);
    events.publishEvent(new OrderReceived(order.getId(), restaurant.name(), order.getPlacedAt()));
    return order;
  }

  @Transactional(readOnly = true)
  public Order get(long orderId) {
    return repository.findById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
  }

  /** Comes too late when the order is already cancelled. Then the payment module gives the money back. */
  public void paymentReceived(long orderId) {
    var order = get(orderId);
    if (order.getState() == OrderState.AWAITING_PAYMENT) {
      order.paid();
    }
  }

  public void paymentDeclined(long orderId) {
    var order = get(orderId);
    if (order.getState() == OrderState.AWAITING_PAYMENT) {
      order.paymentDeclined();
    }
  }

  public Order accept(long orderId, Instant readyBy) {
    var order = change(orderId, it -> it.accept(readyBy));
    var restaurant = restaurants.get(order.getRestaurantId());
    events.publishEvent(new OrderAccepted(orderId, restaurant.name(), restaurant.address(),
        order.getDeliveryAddress(), readyBy, Instant.now()));
    return order;
  }

  public Order startPreparing(long orderId) {
    var order = change(orderId, Order::startPreparing);
    events.publishEvent(new OrderPreparationStarted(orderId, Instant.now()));
    return order;
  }

  public Order finishPreparing(long orderId) {
    var order = change(orderId, Order::finishPreparing);
    events.publishEvent(new OrderReady(orderId, Instant.now()));
    return order;
  }

  public Order cancel(long orderId) {
    var order = change(orderId, Order::cancel);
    payments.cancel(orderId);
    events.publishEvent(new OrderCancelled(orderId, Instant.now()));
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
