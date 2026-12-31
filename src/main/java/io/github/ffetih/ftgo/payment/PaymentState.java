package io.github.ffetih.ftgo.payment;

enum PaymentState {

  /** We do not know the answer of the provider yet. */
  REQUESTED,

  /** The bank wants to hear from the consumer that it is really him (3-D Secure). */
  NEEDS_CONFIRMATION,

  /** The consumer did not confirm in time, so we close it. We do not know yet if he was faster. */
  EXPIRING,

  PAID,

  DECLINED,

  /** Nobody wants it any more, but we do not know yet if the provider has taken the money. */
  CANCELLING,

  /** Closed before any money moved. */
  CANCELLED,

  /** The provider has the money and has to give it back. */
  REFUNDING,

  REFUNDED,

  /** The provider does not give it back, for example because the bank already argues about it. Work for a person. */
  REFUND_REFUSED;

  /** The provider still has to tell us how it ends. */
  boolean isOpen() {
    return this == REQUESTED || this == NEEDS_CONFIRMATION || this == EXPIRING || this == CANCELLING;
  }

  /** We want no money any more. */
  boolean isClosing() {
    return this == EXPIRING || this == CANCELLING;
  }

}
