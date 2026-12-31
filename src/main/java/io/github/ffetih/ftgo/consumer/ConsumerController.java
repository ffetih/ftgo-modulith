package io.github.ffetih.ftgo.consumer;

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

import java.math.BigDecimal;
import java.net.URI;

@RestController
@RequestMapping("/consumers")
class ConsumerController {

  private final ConsumerRepository repository;

  ConsumerController(ConsumerRepository repository) {
    this.repository = repository;
  }

  @PostMapping
  ResponseEntity<ConsumerResponse> create(@Valid @RequestBody NewConsumer request) {
    var consumer = repository.save(new Consumer(request.firstName(), request.lastName()));
    return ResponseEntity.created(URI.create("/consumers/" + consumer.getId())).body(ConsumerResponse.of(consumer));
  }

  @GetMapping("/{id}")
  ResponseEntity<ConsumerResponse> get(@PathVariable("id") long id) {
    return ResponseEntity.of(repository.findById(id).map(ConsumerResponse::of));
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
