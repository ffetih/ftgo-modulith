package io.github.ffetih.ftgo.courier;

enum CourierState {

  OFF_DUTY,

  /** On duty, and without a delivery. */
  FREE,

  /** Has a delivery, only one at a time. */
  BUSY

}
