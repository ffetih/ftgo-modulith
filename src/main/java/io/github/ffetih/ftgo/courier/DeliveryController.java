package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.shared.Address;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/deliveries")
class DeliveryController {

  private final DeliveryRepository repository;

  private final Dispatcher dispatcher;

  DeliveryController(DeliveryRepository repository, Dispatcher dispatcher) {
    this.repository = repository;
    this.dispatcher = dispatcher;
  }

  @GetMapping("/{orderId}")
  ResponseEntity<DeliveryResponse> get(@PathVariable("orderId") long orderId) {
    return ResponseEntity.of(repository.findById(orderId).map(DeliveryResponse::of));
  }

  @PostMapping("/{orderId}/picked-up")
  DeliveryResponse pickUp(@PathVariable("orderId") long orderId) {
    return DeliveryResponse.of(dispatcher.pickUp(orderId));
  }

  @PostMapping("/{orderId}/delivered")
  DeliveryResponse deliver(@PathVariable("orderId") long orderId) {
    return DeliveryResponse.of(dispatcher.deliver(orderId));
  }

  record DeliveryResponse(
      long orderId,
      DeliveryState state,
      Long courierId,
      String restaurantName,
      Address pickupAddress,
      Address deliveryAddress,
      Instant readyBy) {

    static DeliveryResponse of(Delivery delivery) {
      return new DeliveryResponse(delivery.getOrderId(), delivery.getState(), delivery.getCourierId(),
          delivery.getRestaurantName(), delivery.getPickupAddress(), delivery.getDeliveryAddress(),
          delivery.getReadyBy());
    }

  }

}
