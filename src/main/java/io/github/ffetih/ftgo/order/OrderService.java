package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.Consumers;
import io.github.ffetih.ftgo.payment.Payments;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import io.github.ffetih.ftgo.shared.Address;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.function.Predicate;

/** Every method is one transaction, also over the modules that it asks. */
@Service
@Transactional
class OrderService {

  private static final Limit LONGEST_LIST = Limit.of(50);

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

  public Order place(String userId, long restaurantId, Address deliveryAddress, List<Item> items, String cardToken) {
    var consumerId = consumers.idOf(userId);
    var restaurant = restaurants.get(restaurantId);
    // the price comes from the menu, never from the request
    var lines = items.stream().map(item -> {
      var menuItem = restaurant.item(item.menuItemId());
      return new OrderLine(menuItem.id(), menuItem.name(), menuItem.price(), item.quantity());
    }).toList();

    var order = new Order(consumerId, restaurantId, restaurant.name(), deliveryAddress, lines, Instant.now());
    consumers.checkOrder(consumerId, order.getTotal());
    repository.save(order);
    payments.request(order.getId(), order.getTotal(), cardToken, userId);
    events.publishEvent(new OrderReceived(order.getId(), order.getRestaurantId(), restaurant.name(), order.getTotal(),
        order.getPlacedAt()));
    return order;
  }

  @Transactional(readOnly = true)
  public Order get(long orderId, String userId) {
    return find(orderId, order -> isConsumer(order, userId) || isRestaurant(order, userId));
  }

  /** The newest first. */
  @Transactional(readOnly = true)
  public List<Order> ofConsumer(String userId) {
    return consumers.findIdOf(userId)
        .map(consumerId -> repository.newestOfConsumer(consumerId, LONGEST_LIST))
        .map(repository::findByIdInOrderByIdDesc)
        .orElse(List.of());
  }

  /** The newest first. Without those that are not paid, the kitchen has nothing to do with them. */
  @Transactional(readOnly = true)
  public List<Order> ofRestaurant(long restaurantId, String userId) {
    if (!restaurants.isManager(restaurantId, userId)) {
      return List.of();
    }
    return repository.findByIdInOrderByIdDesc(
        repository.newestOfRestaurant(restaurantId, OrderState.NOT_PAID, LONGEST_LIST));
  }

  /** Comes too late when the order is already cancelled. Then the payment module gives the money back. */
  public void paymentReceived(long orderId) {
    var order = find(orderId, any -> true);
    if (order.getState() == OrderState.AWAITING_PAYMENT) {
      order.paid();
    }
  }

  public void paymentDeclined(long orderId) {
    var order = find(orderId, any -> true);
    if (order.getState() == OrderState.AWAITING_PAYMENT) {
      order.paymentDeclined();
    }
  }

  public Order accept(long orderId, Instant readyBy, String userId) {
    var order = find(orderId, it -> isRestaurant(it, userId));
    order.accept(readyBy);
    var restaurant = restaurants.get(order.getRestaurantId());
    events.publishEvent(new OrderAccepted(orderId, restaurant.name(), restaurant.address(),
        order.getDeliveryAddress(), readyBy, Instant.now()));
    return order;
  }

  public Order startPreparing(long orderId, String userId) {
    var order = find(orderId, it -> isRestaurant(it, userId));
    order.startPreparing();
    events.publishEvent(new OrderPreparationStarted(orderId, Instant.now()));
    return order;
  }

  public Order finishPreparing(long orderId, String userId) {
    var order = find(orderId, it -> isRestaurant(it, userId));
    order.finishPreparing();
    events.publishEvent(new OrderReady(orderId, Instant.now()));
    return order;
  }

  /** The consumer does not want it any more, or the restaurant cannot make it. */
  public Order cancel(long orderId, String userId) {
    var order = get(orderId, userId);
    order.cancel();
    if (!payments.cancel(orderId)) {
      // the bank was faster, and we only have not heard it yet
      throw new WrongOrderStateException("cancel", OrderState.PAYMENT_DECLINED);
    }
    events.publishEvent(new OrderCancelled(orderId, Instant.now()));
    return order;
  }

  /** Somebody else's order is "not found" and not "forbidden", so nobody learns which numbers exist. */
  private Order find(long orderId, Predicate<Order> isAllowed) {
    return repository.findById(orderId)
        .filter(isAllowed)
        .orElseThrow(() -> new OrderNotFoundException(orderId));
  }

  private boolean isConsumer(Order order, String userId) {
    return consumers.isUser(order.getConsumerId(), userId);
  }

  private boolean isRestaurant(Order order, String userId) {
    return order.isForTheRestaurant() && restaurants.isManager(order.getRestaurantId(), userId);
  }

  /** What the consumer wants, and how many. */
  record Item(String menuItemId, int quantity) {
  }

}
