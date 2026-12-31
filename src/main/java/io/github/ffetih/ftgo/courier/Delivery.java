package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.shared.Address;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Set;

/** The way of one order from the restaurant to the consumer. It has the id of the order, so there is only one. */
@Entity
@Table(schema = "couriers", name = "deliveries")
class Delivery {

  @Id
  private Long orderId;

  /** Empty as long as it is not saved. This is how Spring Data sees that it is new, because we set the id ourselves. */
  @Version
  private Long version;

  @Enumerated(EnumType.STRING)
  private DeliveryState state;

  private Long courierId;

  private String restaurantName;

  @Embedded
  @AttributeOverride(name = "street1", column = @Column(name = "pickup_street1"))
  @AttributeOverride(name = "street2", column = @Column(name = "pickup_street2"))
  @AttributeOverride(name = "city", column = @Column(name = "pickup_city"))
  @AttributeOverride(name = "state", column = @Column(name = "pickup_state"))
  @AttributeOverride(name = "zip", column = @Column(name = "pickup_zip"))
  private Address pickupAddress;

  @Embedded
  @AttributeOverride(name = "street1", column = @Column(name = "delivery_street1"))
  @AttributeOverride(name = "street2", column = @Column(name = "delivery_street2"))
  @AttributeOverride(name = "city", column = @Column(name = "delivery_city"))
  @AttributeOverride(name = "state", column = @Column(name = "delivery_state"))
  @AttributeOverride(name = "zip", column = @Column(name = "delivery_zip"))
  private Address deliveryAddress;

  private Instant readyBy;

  private boolean foodReady;

  protected Delivery() {
  }

  Delivery(OrderAccepted order) {
    this.orderId = order.orderId();
    this.restaurantName = order.restaurantName();
    this.pickupAddress = order.restaurantAddress();
    this.deliveryAddress = order.deliveryAddress();
    this.readyBy = order.readyBy();
    this.state = DeliveryState.WAITING;
  }

  void assignTo(long courierId) {
    move("assign", Set.of(DeliveryState.WAITING), DeliveryState.ASSIGNED);
    this.courierId = courierId;
  }

  void foodIsReady() {
    foodReady = true;
  }

  void pickUp() {
    move("pick up", Set.of(DeliveryState.ASSIGNED), DeliveryState.PICKED_UP);
  }

  void deliver() {
    move("deliver", Set.of(DeliveryState.PICKED_UP), DeliveryState.DELIVERED);
  }

  void cancel() {
    move("cancel", Set.of(DeliveryState.WAITING, DeliveryState.ASSIGNED), DeliveryState.CANCELLED);
  }

  private void move(String action, Set<DeliveryState> allowed, DeliveryState next) {
    if (!allowed.contains(state)) {
      throw new NotPossibleException("Cannot " + action + " a delivery that is " + state);
    }
    state = next;
  }

  Long getOrderId() {
    return orderId;
  }

  DeliveryState getState() {
    return state;
  }

  Long getCourierId() {
    return courierId;
  }

  String getRestaurantName() {
    return restaurantName;
  }

  Address getPickupAddress() {
    return pickupAddress;
  }

  Address getDeliveryAddress() {
    return deliveryAddress;
  }

  Instant getReadyBy() {
    return readyBy;
  }

  boolean isFoodReady() {
    return foodReady;
  }

}
