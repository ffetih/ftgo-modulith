package io.github.ffetih.ftgo.tracking;

import io.github.ffetih.ftgo.order.Orders;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/tracking")
class TrackingController {

  private final TrackingRepository repository;

  private final TrackingStreams streams;

  private final Orders orders;

  TrackingController(TrackingRepository repository, TrackingStreams streams, Orders orders) {
    this.repository = repository;
    this.streams = streams;
    this.orders = orders;
  }

  /** Many at once, for a list: /tracking?order=1&order=2. Orders that are not mine are missing in the answer. */
  @Operation(summary = "The stories of many orders")
  @GetMapping
  @PreAuthorize("hasAnyRole('consumer', 'restaurant')")
  List<Tracking> list(@RequestParam("order") @Size(max = 50) List<Long> orderIds, Principal user) {
    return repository.findAll(orders.visibleTo(orderIds, user.getName()));
  }

  /** Just after the order the list can be empty, the first event comes in a moment. */
  @Operation(summary = "All that has happened with an order")
  @GetMapping("/{orderId}")
  @PreAuthorize("hasAnyRole('consumer', 'restaurant')")
  Tracking get(@PathVariable("orderId") long orderId, Principal user) {
    check(orderId, user);
    return repository.find(orderId);
  }

  @Operation(summary = "The same, and again after every change")
  @GetMapping(path = "/{orderId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @PreAuthorize("hasAnyRole('consumer', 'restaurant')")
  ResponseEntity<SseEmitter> stream(@PathVariable("orderId") long orderId, Principal user) {
    check(orderId, user);
    return ResponseEntity.ok()
        // nginx would collect the messages and send them together, much too late
        .header("X-Accel-Buffering", "no")
        .body(streams.open(orderId));
  }

  private void check(long orderId, Principal user) {
    if (!orders.isVisibleTo(orderId, user.getName())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
  }

}
