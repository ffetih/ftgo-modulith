package io.github.ffetih.ftgo.courier;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/couriers")
class CourierController {

  private final CourierRepository repository;

  private final Dispatcher dispatcher;

  CourierController(CourierRepository repository, Dispatcher dispatcher) {
    this.repository = repository;
    this.dispatcher = dispatcher;
  }

  @PostMapping
  ResponseEntity<CourierResponse> create(@Valid @RequestBody NewCourier request) {
    var courier = repository.save(new Courier(request.firstName(), request.lastName()));
    return ResponseEntity.created(URI.create("/couriers/" + courier.getId())).body(CourierResponse.of(courier));
  }

  @GetMapping("/{id}")
  ResponseEntity<CourierResponse> get(@PathVariable("id") long id) {
    return ResponseEntity.of(repository.findById(id).map(CourierResponse::of));
  }

  @PostMapping("/{id}/on-duty")
  CourierResponse startWork(@PathVariable("id") long id) {
    return CourierResponse.of(dispatcher.startWork(id));
  }

  @PostMapping("/{id}/off-duty")
  CourierResponse stopWork(@PathVariable("id") long id) {
    return CourierResponse.of(dispatcher.stopWork(id));
  }

  record NewCourier(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName) {
  }

  record CourierResponse(long id, String firstName, String lastName, CourierState state) {

    static CourierResponse of(Courier courier) {
      return new CourierResponse(courier.getId(), courier.getFirstName(), courier.getLastName(), courier.getState());
    }

  }

}
