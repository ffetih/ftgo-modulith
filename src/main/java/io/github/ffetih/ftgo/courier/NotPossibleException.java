package io.github.ffetih.ftgo.courier;

/** The courier or the delivery is not in the right state for this. */
class NotPossibleException extends RuntimeException {

  NotPossibleException(String message) {
    super(message);
  }

}
