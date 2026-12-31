package io.github.ffetih.ftgo.payment;

/**
 * What the provider says about a charge.
 *
 * @param confirmationUrl the page of the bank, only for NEEDS_CONFIRMATION
 */
record ChargeResult(Outcome outcome, String confirmationUrl) {

  static final ChargeResult PAID = new ChargeResult(Outcome.PAID, null);

  /** No money has moved, and it never will. */
  static final ChargeResult NOT_PAID = new ChargeResult(Outcome.NOT_PAID, null);

  static ChargeResult needsConfirmation(String url) {
    return new ChargeResult(Outcome.NEEDS_CONFIRMATION, url);
  }

  enum Outcome { PAID, NOT_PAID, NEEDS_CONFIRMATION }

}
