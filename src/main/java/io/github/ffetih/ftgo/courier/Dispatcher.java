package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.order.OrderAccepted;
import io.github.ffetih.ftgo.order.OrderState;
import io.github.ffetih.ftgo.order.Orders;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Brings free couriers and waiting deliveries together.
 *
 * <p>Both can appear at the same moment. Then each transaction would not see the other one, and both would wait for
 * ever. So every change here first takes the same lock, and only one runs at a time.
 */
@Service
@Transactional
class Dispatcher {

  private final CourierRepository couriers;

  private final DeliveryRepository deliveries;

  private final Orders orders;

  private final JdbcClient jdbc;

  private final ApplicationEventPublisher events;

  Dispatcher(CourierRepository couriers, DeliveryRepository deliveries, Orders orders, JdbcClient jdbc,
      ApplicationEventPublisher events) {
    this.couriers = couriers;
    this.deliveries = deliveries;
    this.orders = orders;
    this.jdbc = jdbc;
    this.events = events;
  }

  /** The same event can come twice, and it can come after the order was cancelled. */
  public void add(OrderAccepted order) {
    lock();
    var state = orders.stateOf(order.orderId());
    if (deliveries.existsById(order.orderId()) || state == OrderState.CANCELLED) {
      return;
    }
    var delivery = new Delivery(order);
    if (state == OrderState.READY) {
      delivery.foodIsReady();
    }
    deliveries.save(delivery);
    dispatch();
  }

  /** When there is no delivery yet, add() comes later and sees it in the state of the order. */
  public void foodIsReady(long orderId) {
    lock();
    deliveries.findById(orderId).ifPresent(Delivery::foodIsReady);
  }

  /** Does nothing when there is no delivery: then the restaurant has not accepted the order, or add() comes later. */
  public void cancel(long orderId) {
    lock();
    deliveries.findById(orderId)
        .filter(delivery -> delivery.getState() != DeliveryState.CANCELLED)
        .ifPresent(delivery -> {
          delivery.cancel();
          release(delivery);
          dispatch();
        });
  }

  public Courier startWork(long courierId) {
    lock();
    var courier = courier(courierId);
    courier.startWork(Instant.now());
    dispatch();
    return courier;
  }

  public Courier stopWork(long courierId) {
    lock();
    var courier = courier(courierId);
    courier.stopWork();
    return courier;
  }

  public Delivery pickUp(long orderId) {
    lock();
    var delivery = delivery(orderId);
    if (orders.stateOf(orderId) != OrderState.READY) {
      throw new NotPossibleException("The kitchen is not done with order " + orderId);
    }
    delivery.pickUp();
    events.publishEvent(new DeliveryPickedUp(orderId, Instant.now()));
    return delivery;
  }

  public Delivery deliver(long orderId) {
    lock();
    var delivery = delivery(orderId);
    delivery.deliver();
    events.publishEvent(new DeliveryArrived(orderId, Instant.now()));
    release(delivery);
    dispatch();
    return delivery;
  }

  /** The delivery that is ready first goes to the courier who is free for the longest time. */
  private void dispatch() {
    while (true) {
      var courier = couriers.findFirstByStateOrderByFreeSince(CourierState.FREE);
      var delivery = deliveries.findFirstByStateOrderByReadyBy(DeliveryState.WAITING);
      if (courier.isEmpty() || delivery.isEmpty()) {
        return;
      }
      delivery.get().assignTo(courier.get().getId());
      courier.get().takeDelivery();
      events.publishEvent(
          new DeliveryAssigned(delivery.get().getOrderId(), courier.get().getId(), courier.get().getFirstName(),
              Instant.now()));
    }
  }

  private void release(Delivery delivery) {
    if (delivery.getCourierId() != null) {
      courier(delivery.getCourierId()).becomeFree(Instant.now());
    }
  }

  private Courier courier(long courierId) {
    return couriers.findById(courierId)
        .orElseThrow(() -> new NotFoundException("There is no courier " + courierId));
  }

  private Delivery delivery(long orderId) {
    return deliveries.findById(orderId)
        .orElseThrow(() -> new NotFoundException("There is no delivery for order " + orderId));
  }

  /** PostgreSQL gives it back at the end of the transaction. The number only has to be the same everywhere here. */
  private void lock() {
    jdbc.sql("select pg_advisory_xact_lock(1)").query(row -> {
    });
  }

}
