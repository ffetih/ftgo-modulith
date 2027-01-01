package io.github.ffetih.ftgo.consumer;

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

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;

@RestController
@RequestMapping("/consumers")
class ConsumerController {

  private final ConsumerRepository repository;

  ConsumerController(ConsumerRepository repository) {
    this.repository = repository;
  }

  /** The name comes from the request, but who it is comes from the token. */
  @Operation(summary = "Become a consumer")
  @PostMapping
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<ConsumerResponse> create(@Valid @RequestBody NewConsumer request, Principal user) {
    try {
      var consumer = repository.save(new Consumer(user.getName(), request.firstName(), request.lastName()));
      return ResponseEntity.created(URI.create("/consumers/" + consumer.getId())).body(ConsumerResponse.of(consumer));
    } catch (DataIntegrityViolationException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "You are already a consumer");
    }
  }

  /** Not found means: logged in, but not a consumer yet. */
  @Operation(summary = "Me as a consumer, 404 before I am one")
  @GetMapping("/me")
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<ConsumerResponse> getMe(Principal user) {
    return ResponseEntity.of(repository.findByUserId(user.getName()).map(ConsumerResponse::of));
  }

  @Operation(summary = "A consumer, only myself")
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('consumer')")
  ResponseEntity<ConsumerResponse> get(@PathVariable("id") long id, Principal user) {
    return ResponseEntity.of(repository.findById(id)
        .filter(consumer -> consumer.getUserId().equals(user.getName()))
        .map(ConsumerResponse::of));
  }

  record NewConsumer(@NotBlank @Size(max = 100) String firstName, @NotBlank @Size(max = 100) String lastName) {
  }

  record ConsumerResponse(long id, String firstName, String lastName, BigDecimal orderLimit) {

    static ConsumerResponse of(Consumer consumer) {
      return new ConsumerResponse(consumer.getId(), consumer.getFirstName(), consumer.getLastName(),
          consumer.getOrderLimit().amount());
    }

  }

}
