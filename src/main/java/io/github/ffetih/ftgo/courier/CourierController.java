package io.github.ffetih.ftgo.courier;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.security.Principal;

@RestController
@RequestMapping("/couriers")
class CourierController {

  private final CourierRepository repository;

  private final Dispatcher dispatcher;

  CourierController(CourierRepository repository, Dispatcher dispatcher) {
    this.repository = repository;
    this.dispatcher = dispatcher;
  }

  @Operation(summary = "Become a courier")
  @PostMapping
  @PreAuthorize("hasRole('courier')")
  ResponseEntity<CourierResponse> create(@Valid @RequestBody NewCourier request, Principal user) {
    try {
      var courier = repository.save(new Courier(user.getName(), request.firstName(), request.lastName()));
      return ResponseEntity.created(URI.create("/couriers/" + courier.getId())).body(CourierResponse.of(courier));
    } catch (DataIntegrityViolationException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "You are already a courier");
    }
  }

  /** Not found means: logged in, but not a courier yet. */
  @Operation(summary = "Me as a courier, 404 before I am one")
  @GetMapping("/me")
  @PreAuthorize("hasRole('courier')")
  ResponseEntity<CourierResponse> getMe(Principal user) {
    return ResponseEntity.of(repository.findByUserId(user.getName()).map(CourierResponse::of));
  }

  @Operation(summary = "A courier, only myself")
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('courier')")
  CourierResponse get(@PathVariable("id") long id, Principal user) {
    return CourierResponse.of(own(id, user));
  }

  @Operation(summary = "Start to work, and get the next waiting delivery")
  @PostMapping("/{id}/on-duty")
  @PreAuthorize("hasRole('courier')")
  CourierResponse startWork(@PathVariable("id") long id, Principal user) {
    return CourierResponse.of(dispatcher.startWork(own(id, user).getId()));
  }

  @Operation(summary = "Stop to work, not possible with a delivery")
  @PostMapping("/{id}/off-duty")
  @PreAuthorize("hasRole('courier')")
  CourierResponse stopWork(@PathVariable("id") long id, Principal user) {
    return CourierResponse.of(dispatcher.stopWork(own(id, user).getId()));
  }

  private Courier own(long id, Principal user) {
    return repository.findById(id)
        .filter(courier -> courier.isUser(user.getName()))
        .orElseThrow(() -> new NotFoundException("There is no courier " + id));
  }

  record NewCourier(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName) {
  }

  record CourierResponse(long id, String firstName, String lastName, CourierState state) {

    static CourierResponse of(Courier courier) {
      return new CourierResponse(courier.getId(), courier.getFirstName(), courier.getLastName(), courier.getState());
    }

  }

}
