package io.github.ffetih.ftgo.consumer;

import io.github.ffetih.ftgo.shared.Money;
import org.springframework.stereotype.Service;

/** What the other modules may ask about consumers. */
@Service
public class Consumers {

  private final ConsumerRepository repository;

  Consumers(ConsumerRepository repository) {
    this.repository = repository;
  }

  /**
   * Returns when this consumer may order for this amount.
   *
   * @throws ConsumerNotFoundException if there is no such consumer
   * @throws OrderLimitExceededException if the amount is over the limit of this consumer
   */
  public void checkOrder(long consumerId, Money total) {
    repository.findById(consumerId)
        .orElseThrow(() -> new ConsumerNotFoundException(consumerId))
        .checkOrder(total);
  }

}
