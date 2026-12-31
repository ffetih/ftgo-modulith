package io.github.ffetih.ftgo.order;

/** Where an order is. Only the order itself moves it from one state to the next. */
public enum OrderState {

  /** The consumer has ordered, the payment provider has not answered yet. */
  AWAITING_PAYMENT,

  PAYMENT_DECLINED,

  /** Paid. The restaurant has not answered yet. */
  PLACED,

  /** The restaurant has said when it will be ready. */
  ACCEPTED,

  /** The kitchen has started. From here on nobody can cancel. */
  PREPARING,

  /** Waits for the courier. */
  READY,

  CANCELLED

}
