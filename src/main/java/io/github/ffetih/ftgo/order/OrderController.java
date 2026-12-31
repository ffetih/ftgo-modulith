package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Address;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/orders")
class OrderController {

  private final OrderService service;

  OrderController(OrderService service) {
    this.service = service;
  }

  @PostMapping
  ResponseEntity<OrderResponse> place(@Valid @RequestBody NewOrder request) {
    if (request.items().stream().map(NewItem::menuItemId).distinct().count() < request.items().size()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The same item is twice in the order");
    }
    var items = request.items().stream()
        .map(item -> new OrderService.Item(item.menuItemId(), item.quantity()))
        .toList();
    var order = service.place(request.consumerId(), request.restaurantId(), request.deliveryAddress(), items,
        request.cardToken());
    return ResponseEntity.created(URI.create("/orders/" + order.getId())).body(OrderResponse.of(order));
  }

  @GetMapping("/{id}")
  OrderResponse get(@PathVariable("id") long id) {
    return OrderResponse.of(service.get(id));
  }

  @PostMapping("/{id}/accept")
  OrderResponse accept(@PathVariable("id") long id, @Valid @RequestBody Acceptance request) {
    return OrderResponse.of(service.accept(id, request.readyBy()));
  }

  @PostMapping("/{id}/preparing")
  OrderResponse startPreparing(@PathVariable("id") long id) {
    return OrderResponse.of(service.startPreparing(id));
  }

  @PostMapping("/{id}/ready")
  OrderResponse finishPreparing(@PathVariable("id") long id) {
    return OrderResponse.of(service.finishPreparing(id));
  }

  @PostMapping("/{id}/cancel")
  OrderResponse cancel(@PathVariable("id") long id) {
    return OrderResponse.of(service.cancel(id));
  }

  record NewOrder(
      @NotNull Long consumerId,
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
      OrderState state,
      Address deliveryAddress,
      List<Line> lines,
      BigDecimal total,
      Instant placedAt,
      Instant readyBy) {

    static OrderResponse of(Order order) {
      return new OrderResponse(order.getId(), order.getConsumerId(), order.getRestaurantId(), order.getState(),
          order.getDeliveryAddress(), order.getLines().stream().map(Line::of).toList(), order.getTotal().amount(),
          order.getPlacedAt(), order.getReadyBy());
    }

  }

  record Line(String menuItemId, String name, BigDecimal price, int quantity) {

    static Line of(OrderLine line) {
      return new Line(line.menuItemId(), line.name(), line.price().amount(), line.quantity());
    }

  }

}
