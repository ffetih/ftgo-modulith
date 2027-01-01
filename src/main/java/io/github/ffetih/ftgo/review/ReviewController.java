package io.github.ffetih.ftgo.review;

import io.github.ffetih.ftgo.order.Orders;
import io.github.ffetih.ftgo.review.ReviewRepository.Rating;
import io.github.ffetih.ftgo.review.ReviewRepository.Review;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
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

import java.net.URI;
import java.security.Principal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/reviews")
class ReviewController {

  private final ReviewRepository repository;

  private final Orders orders;

  ReviewController(ReviewRepository repository, Orders orders) {
    this.repository = repository;
    this.orders = orders;
  }

  /** The restaurant comes from the order and not from the request, or somebody could review any restaurant. */
  @Operation(summary = "Review an order that has arrived, once")
  @PostMapping
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<Review> create(@Valid @RequestBody NewReview request, Principal user) {
    var restaurantId = orders.restaurantOfMyOrder(request.orderId(), user.getName())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    if (!repository.isDelivered(request.orderId())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This order is not delivered yet");
    }
    var comment = request.comment() == null || request.comment().isBlank() ? null : request.comment().strip();
    var review = new Review(request.stars(), comment, Instant.now());
    if (!repository.add(request.orderId(), restaurantId, review)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "You have already reviewed this order");
    }
    return ResponseEntity.created(URI.create("/reviews/" + request.orderId())).body(review);
  }

  /** My review of an order. */
  @Operation(summary = "My review of an order")
  @GetMapping("/{orderId}")
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<Review> get(@PathVariable("orderId") long orderId, Principal user) {
    return ResponseEntity.of(orders.restaurantOfMyOrder(orderId, user.getName())
        .flatMap(restaurantId -> repository.find(orderId)));
  }

  /** Open for everybody, the newest 20. */
  @Operation(summary = "The newest reviews of a restaurant, without names")
  @GetMapping(params = "restaurantId")
  List<Review> list(@RequestParam("restaurantId") long restaurantId) {
    return repository.newestOf(restaurantId);
  }

  /** Open for everybody: /reviews/ratings?restaurant=1&restaurant=2 */
  @Operation(summary = "The averages of many restaurants")
  @GetMapping("/ratings")
  List<Rating> ratings(@RequestParam("restaurant") @Size(min = 1, max = 100) List<Long> restaurantIds) {
    return repository.ratingsOf(restaurantIds);
  }

  record NewReview(
      @NotNull Long orderId,
      @NotNull @Min(1) @Max(5) Integer stars,
      @Size(max = 500) String comment) {
  }

}
