package io.github.ffetih.ftgo.review;

import io.github.ffetih.ftgo.courier.DeliveryArrived;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
class ReviewListener {

  private final ReviewRepository repository;

  ReviewListener(ReviewRepository repository) {
    this.repository = repository;
  }

  /** Only food that has arrived can be reviewed. */
  @ApplicationModuleListener
  void on(DeliveryArrived event) {
    repository.addDelivery(event.orderId(), event.at());
  }

}
