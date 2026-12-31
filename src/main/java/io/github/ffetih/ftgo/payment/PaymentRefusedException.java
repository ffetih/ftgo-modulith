package io.github.ffetih.ftgo.payment;

/** The provider will never do this, for example because the amount is too small. So it makes no sense to ask again. */
class PaymentRefusedException extends RuntimeException {

  PaymentRefusedException(String reason, Throwable cause) {
    super(reason, cause);
  }

}
