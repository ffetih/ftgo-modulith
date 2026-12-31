package io.github.ffetih.ftgo.consumer;

import io.github.ffetih.ftgo.shared.Money;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** What the other modules may ask about consumers. */
@Service
public class Consumers {

  private final ConsumerRepository repository;

  Consumers(ConsumerRepository repository) {
    this.repository = repository;
  }

  /**
   * @param userId from the token
   * @throws ConsumerNotFoundException if this user is not a consumer yet
   */
  public long idOf(String userId) {
    return repository.findByUserId(userId)
        .orElseThrow(() -> new ConsumerNotFoundException("You are not a consumer yet"))
        .getId();
  }

  /** Empty if this user is not a consumer yet. */
  public Optional<Long> findIdOf(String userId) {
    return repository.findByUserId(userId).map(Consumer::getId);
  }

  public boolean isUser(long consumerId, String userId) {
    return repository.findById(consumerId).filter(consumer -> consumer.getUserId().equals(userId)).isPresent();
  }

  /**
   * Returns when this consumer may order for this amount.
   *
   * @throws ConsumerNotFoundException if there is no such consumer
   * @throws OrderLimitExceededException if the amount is over the limit of this consumer
   */
  public void checkOrder(long consumerId, Money total) {
    repository.findById(consumerId)
        .orElseThrow(() -> new ConsumerNotFoundException("There is no consumer " + consumerId))
        .checkOrder(total);
  }

}
