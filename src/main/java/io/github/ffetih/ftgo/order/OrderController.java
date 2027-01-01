package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Address;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/orders")
class OrderController {

  private final OrderService service;

  OrderController(OrderService service) {
    this.service = service;
  }

  @Operation(summary = "Order something, with the prices of the menu")
  @PostMapping
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<OrderResponse> place(@Valid @RequestBody NewOrder request, Principal user) {
    if (request.items().stream().map(NewItem::menuItemId).distinct().count() < request.items().size()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The same item is twice in the order");
    }
    var items = request.items().stream()
        .map(item -> new OrderService.Item(item.menuItemId(), item.quantity()))
        .toList();
    var order = service.place(user.getName(), request.restaurantId(), request.deliveryAddress(), items,
        request.cardToken());
    return ResponseEntity.created(URI.create("/orders/" + order.getId())).body(OrderResponse.of(order));
  }

  /** My orders, the newest 50. */
  @Operation(summary = "My orders. With restaurantId: the paid orders for my kitchen")
  @GetMapping
  @PreAuthorize("hasRole('consumer')")
  List<OrderResponse> listMine(Principal user) {
    return service.ofConsumer(user.getName()).stream().map(OrderResponse::of).toList();
  }

  /** What the kitchen has to do, the newest 50. It is empty for a restaurant that is not mine. */
  @GetMapping(params = "restaurantId")
  @PreAuthorize("hasRole('restaurant')")
  List<OrderResponse> listOfRestaurant(@RequestParam("restaurantId") long restaurantId, Principal user) {
    return service.ofRestaurant(restaurantId, user.getName()).stream().map(OrderResponse::of).toList();
  }

  @Operation(summary = "One order, for its consumer and its restaurant")
  @GetMapping("/{id}")
  @PreAuthorize("hasAnyRole('consumer', 'restaurant')")
  OrderResponse get(@PathVariable("id") long id, Principal user) {
    return OrderResponse.of(service.get(id, user.getName()));
  }

  @Operation(summary = "Take the order and say when it will be ready")
  @PostMapping("/{id}/accept")
  @PreAuthorize("hasRole('restaurant')")
  OrderResponse accept(@PathVariable("id") long id, @Valid @RequestBody Acceptance request, Principal user) {
    return OrderResponse.of(service.accept(id, request.readyBy(), user.getName()));
  }

  @Operation(summary = "The kitchen starts")
  @PostMapping("/{id}/preparing")
  @PreAuthorize("hasRole('restaurant')")
  OrderResponse startPreparing(@PathVariable("id") long id, Principal user) {
    return OrderResponse.of(service.startPreparing(id, user.getName()));
  }

  @Operation(summary = "The kitchen is done")
  @PostMapping("/{id}/ready")
  @PreAuthorize("hasRole('restaurant')")
  OrderResponse finishPreparing(@PathVariable("id") long id, Principal user) {
    return OrderResponse.of(service.finishPreparing(id, user.getName()));
  }

  @Operation(summary = "Cancel until the kitchen starts, the money goes back")
  @PostMapping("/{id}/cancel")
  @PreAuthorize("hasAnyRole('consumer', 'restaurant')")
  OrderResponse cancel(@PathVariable("id") long id, Principal user) {
    return OrderResponse.of(service.cancel(id, user.getName()));
  }

  record NewOrder(
      @NotNull Long restaurantId,
      @NotNull @Valid Address deliveryAddress,
      @NotEmpty List<@NotNull @Valid NewItem> items,
      @NotBlank @Size(max = 200) String cardToken) {
  }

  record NewItem(@NotBlank String menuItemId, @NotNull @Positive @Max(99) Integer quantity) {
  }

  record Acceptance(@NotNull @Future Instant readyBy) {
  }

  record OrderResponse(
      long id,
      long consumerId,
      long restaurantId,
      String restaurantName,
      OrderState state,
      Address deliveryAddress,
      List<Line> lines,
      BigDecimal total,
      Instant placedAt,
      Instant readyBy) {

    static OrderResponse of(Order order) {
      return new OrderResponse(order.getId(), order.getConsumerId(), order.getRestaurantId(),
          order.getRestaurantName(), order.getState(), order.getDeliveryAddress(),
          order.getLines().stream().map(Line::of).toList(), order.getTotal().amount(), order.getPlacedAt(),
          order.getReadyBy());
    }

  }

  record Line(String menuItemId, String name, BigDecimal price, int quantity) {

    static Line of(OrderLine line) {
      return new Line(line.menuItemId(), line.name(), line.price().amount(), line.quantity());
    }

  }

}
