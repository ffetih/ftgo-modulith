package io.github.ffetih.ftgo.tracking;

/** What can happen with an order, as the consumer sees it. */
enum Step {
  RECEIVED,
  CONFIRMATION_NEEDED,
  PAID,
  PAYMENT_DECLINED,
  ACCEPTED,
  COURIER_FOUND,
  PREPARING,
  READY,
  ON_THE_WAY,
  DELIVERED,
  CANCELLED,
  NOTHING_PAID,
  MONEY_BACK,
  MONEY_NOT_BACK
}
