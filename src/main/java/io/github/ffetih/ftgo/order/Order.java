package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Address;
import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** It knows the consumer and the restaurant only by their ids, because they belong to other modules. */
@Entity
@Table(schema = "orders", name = "orders")
class Order {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** When two people change the same order at the same time, the second one fails. */
  @Version
  private long version;

  private long consumerId;

  private long restaurantId;

  /** A copy, so nobody has to ask for it in a list. */
  private String restaurantName;

  @Embedded
  @AttributeOverride(name = "street1", column = @Column(name = "delivery_street1"))
  @AttributeOverride(name = "street2", column = @Column(name = "delivery_street2"))
  @AttributeOverride(name = "city", column = @Column(name = "delivery_city"))
  @AttributeOverride(name = "state", column = @Column(name = "delivery_state"))
  @AttributeOverride(name = "zip", column = @Column(name = "delivery_zip"))
  private Address deliveryAddress;

  @Enumerated(EnumType.STRING)
  private OrderState state;

  @ElementCollection
  @CollectionTable(schema = "orders", name = "order_lines", joinColumns = @JoinColumn(name = "order_id"))
  @OrderBy("menuItemId")
  private List<OrderLine> lines = new ArrayList<>();

  @Embedded
  @AttributeOverride(name = "amount", column = @Column(name = "total"))
  private Money total;

  private Instant placedAt;

  private Instant readyBy;

  protected Order() {
  }

  Order(long consumerId, long restaurantId, String restaurantName, Address deliveryAddress, List<OrderLine> lines,
      Instant placedAt) {
    this.consumerId = consumerId;
    this.restaurantId = restaurantId;
    this.restaurantName = restaurantName;
    this.deliveryAddress = deliveryAddress;
    this.lines.addAll(lines);
    this.total = lines.stream().map(OrderLine::total).reduce(Money.ZERO, Money::plus);
    this.placedAt = placedAt;
    this.state = OrderState.AWAITING_PAYMENT;
  }

  void paid() {
    move("place", Set.of(OrderState.AWAITING_PAYMENT), OrderState.PLACED);
  }

  void paymentDeclined() {
    move("decline", Set.of(OrderState.AWAITING_PAYMENT), OrderState.PAYMENT_DECLINED);
  }

  void accept(Instant readyBy) {
    move("accept", Set.of(OrderState.PLACED), OrderState.ACCEPTED);
    this.readyBy = readyBy;
  }

  void startPreparing() {
    move("prepare", Set.of(OrderState.ACCEPTED), OrderState.PREPARING);
  }

  void finishPreparing() {
    move("finish", Set.of(OrderState.PREPARING), OrderState.READY);
  }

  void cancel() {
    move("cancel", Set.of(OrderState.AWAITING_PAYMENT, OrderState.PLACED, OrderState.ACCEPTED), OrderState.CANCELLED);
  }

  boolean isForTheRestaurant() {
    return !OrderState.NOT_PAID.contains(state);
  }

  private void move(String action, Set<OrderState> allowed, OrderState next) {
    if (!allowed.contains(state)) {
      throw new WrongOrderStateException(action, state);
    }
    state = next;
  }

  Long getId() {
    return id;
  }

  long getConsumerId() {
    return consumerId;
  }

  long getRestaurantId() {
    return restaurantId;
  }

  String getRestaurantName() {
    return restaurantName;
  }

  Address getDeliveryAddress() {
    return deliveryAddress;
  }

  OrderState getState() {
    return state;
  }

  List<OrderLine> getLines() {
    return List.copyOf(lines);
  }

  Money getTotal() {
    return total;
  }

  Instant getPlacedAt() {
    return placedAt;
  }

  Instant getReadyBy() {
    return readyBy;
  }

}
