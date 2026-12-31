package io.github.ffetih.ftgo.payment;

enum PaymentState {

  /** We do not know the answer of the provider yet. */
  REQUESTED,

  PAID,

  DECLINED,

  /** Nobody wants it any more, but we do not know yet if the provider has taken the money. */
  CANCELLING,

  /** The provider has the money and has to give it back. */
  REFUNDING,

  REFUNDED

}
