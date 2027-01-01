package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.shared.Address;
import io.github.ffetih.ftgo.shared.Money;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/restaurants")
class RestaurantController {

  private final RestaurantRepository repository;

  RestaurantController(RestaurantRepository repository) {
    this.repository = repository;
  }

  @Operation(summary = "Open a restaurant with its menu")
  @PostMapping
  @PreAuthorize("hasRole('restaurant')")
  ResponseEntity<RestaurantResponse> create(@Valid @RequestBody NewRestaurant request, Principal user) {
    var restaurant = new Restaurant(user.getName(), request.name(), request.address(), toMenu(request.menu()));
    var saved = repository.save(restaurant).toDetails();
    return ResponseEntity.created(URI.create("/restaurants/" + saved.id())).body(RestaurantResponse.of(saved));
  }

  /** Open for everybody. Not more than 100, and without the menus. */
  @Operation(summary = "All restaurants, without the menus")
  @GetMapping
  List<RestaurantSummary> list() {
    return repository.findTop100ByOrderByNameAscIdAsc().stream().map(Restaurant::toSummary).toList();
  }

  /** The restaurants that I run. */
  @Operation(summary = "The restaurants that I run, with the menus")
  @GetMapping("/mine")
  @PreAuthorize("hasRole('restaurant')")
  List<RestaurantResponse> listMine(Principal user) {
    return repository.findByManagerIdOrderById(user.getName()).stream()
        .map(Restaurant::toDetails)
        .map(RestaurantResponse::of)
        .toList();
  }

  /** Open for everybody, a menu is no secret. */
  @Operation(summary = "One restaurant with its menu")
  @GetMapping("/{id}")
  ResponseEntity<RestaurantResponse> get(@PathVariable("id") long id) {
    return ResponseEntity.of(repository.findById(id).map(Restaurant::toDetails).map(RestaurantResponse::of));
  }

  @Operation(summary = "A new menu in place of the old one")
  @PutMapping("/{id}/menu")
  @PreAuthorize("hasRole('restaurant')")
  RestaurantResponse replaceMenu(@PathVariable("id") long id, @Valid @RequestBody NewMenu request, Principal user) {
    var restaurant = mine(id, user);
    restaurant.replaceMenu(toMenu(request.menu()));
    save(restaurant, "Somebody else has just changed this menu");
    return RestaurantResponse.of(restaurant.toDetails());
  }

  /** It is not in the other answers, because everybody can read those. */
  @Operation(summary = "Where the restaurant gets its statements")
  @GetMapping("/{id}/contact")
  @PreAuthorize("hasRole('restaurant')")
  Contact getContact(@PathVariable("id") long id, Principal user) {
    return new Contact(mine(id, user).getContactEmail());
  }

  @Operation(summary = "Change where the restaurant gets its statements, or null for no mails")
  @PutMapping("/{id}/contact")
  @PreAuthorize("hasRole('restaurant')")
  Contact changeContact(@PathVariable("id") long id, @Valid @RequestBody Contact request, Principal user) {
    var restaurant = mine(id, user);
    restaurant.setContactEmail(request.email() == null || request.email().isBlank() ? null : request.email());
    save(restaurant, "Somebody else has just changed this restaurant");
    return new Contact(restaurant.getContactEmail());
  }

  private Restaurant mine(long id, Principal user) {
    return repository.findById(id)
        .filter(it -> it.isManagedBy(user.getName()))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private void save(Restaurant restaurant, String conflict) {
    try {
      repository.save(restaurant);
    } catch (OptimisticLockingFailureException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, conflict);
    }
  }

  private static List<MenuItem> toMenu(List<Item> items) {
    if (items.stream().map(Item::id).distinct().count() < items.size()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Two items of the menu have the same id");
    }
    return items.stream().map(item -> new MenuItem(item.id(), item.name(), new Money(item.price()))).toList();
  }

  record NewRestaurant(
      @NotBlank @Size(max = 200) String name,
      @NotNull @Valid Address address,
      @NotEmpty List<@NotNull @Valid Item> menu) {
  }

  record Contact(@Email @Size(max = 320) String email) {
  }

  record NewMenu(@NotEmpty List<@NotNull @Valid Item> menu) {
  }

  record Item(
      @NotBlank @Size(max = 50) String id,
      @NotBlank @Size(max = 200) String name,
      @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal price) {
  }

  record RestaurantResponse(long id, String name, Address address, List<Item> menu) {

    static RestaurantResponse of(RestaurantDetails restaurant) {
      var items = restaurant.menu().stream()
          .map(item -> new Item(item.id(), item.name(), item.price().amount()))
          .toList();
      return new RestaurantResponse(restaurant.id(), restaurant.name(), restaurant.address(), items);
    }

  }

}
