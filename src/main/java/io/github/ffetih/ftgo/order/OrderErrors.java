package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.consumer.ConsumerNotFoundException;
import io.github.ffetih.ftgo.consumer.OrderLimitExceededException;
import io.github.ffetih.ftgo.restaurant.MenuItemNotFoundException;
import io.github.ffetih.ftgo.restaurant.RestaurantNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** What the caller sees when an order is not possible. */
@RestControllerAdvice(assignableTypes = OrderController.class)
class OrderErrors {

  @ExceptionHandler
  ProblemDetail notFound(OrderNotFoundException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  /** The request is well formed, but it asks for something that we cannot sell. */
  @ExceptionHandler({
      ConsumerNotFoundException.class,
      OrderLimitExceededException.class,
      RestaurantNotFoundException.class,
      MenuItemNotFoundException.class
  })
  ProblemDetail notPossible(RuntimeException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail wrongState(WrongOrderStateException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail changedMeanwhile(OptimisticLockingFailureException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Somebody else has just changed this order");
  }

}
