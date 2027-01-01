package io.github.ffetih.ftgo.courier;

import io.github.ffetih.ftgo.shared.Address;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/deliveries")
class DeliveryController {

  private final DeliveryRepository repository;

  private final CourierRepository couriers;

  private final Dispatcher dispatcher;

  DeliveryController(DeliveryRepository repository, CourierRepository couriers, Dispatcher dispatcher) {
    this.repository = repository;
    this.couriers = couriers;
    this.dispatcher = dispatcher;
  }

  /** My deliveries, the newest 50. Only one of them is not finished, because a courier has only one at a time. */
  @Operation(summary = "My deliveries")
  @GetMapping
  @PreAuthorize("hasRole('courier')")
  List<DeliveryResponse> listMine(Principal user) {
    return couriers.findByUserId(user.getName())
        .map(courier -> repository.findTop50ByCourierIdOrderByOrderIdDesc(courier.getId()))
        .orElse(List.of()).stream()
        .map(DeliveryResponse::of)
        .toList();
  }

  @Operation(summary = "One of my deliveries")
  @GetMapping("/{orderId}")
  @PreAuthorize("hasRole('courier')")
  DeliveryResponse get(@PathVariable("orderId") long orderId, Principal user) {
    return DeliveryResponse.of(own(orderId, user));
  }

  @Operation(summary = "I have the food, possible when the kitchen is done")
  @PostMapping("/{orderId}/picked-up")
  @PreAuthorize("hasRole('courier')")
  DeliveryResponse pickUp(@PathVariable("orderId") long orderId, Principal user) {
    return DeliveryResponse.of(dispatcher.pickUp(own(orderId, user).getOrderId()));
  }

  @Operation(summary = "The consumer has it")
  @PostMapping("/{orderId}/delivered")
  @PreAuthorize("hasRole('courier')")
  DeliveryResponse deliver(@PathVariable("orderId") long orderId, Principal user) {
    return DeliveryResponse.of(dispatcher.deliver(own(orderId, user).getOrderId()));
  }

  /** A delivery never changes its courier, so this is still true when the dispatcher works on it. */
  private Delivery own(long orderId, Principal user) {
    return repository.findById(orderId)
        .filter(delivery -> delivery.getCourierId() != null)
        .filter(delivery -> couriers.findById(delivery.getCourierId()).orElseThrow().isUser(user.getName()))
        .orElseThrow(() -> new NotFoundException("There is no delivery for order " + orderId));
  }

  record DeliveryResponse(
      long orderId,
      DeliveryState state,
      Long courierId,
      String restaurantName,
      Address pickupAddress,
      Address deliveryAddress,
      Instant readyBy,
      boolean foodReady) {

    static DeliveryResponse of(Delivery delivery) {
      return new DeliveryResponse(delivery.getOrderId(), delivery.getState(), delivery.getCourierId(),
          delivery.getRestaurantName(), delivery.getPickupAddress(), delivery.getDeliveryAddress(),
          delivery.getReadyBy(), delivery.isFoodReady());
    }

  }

}
