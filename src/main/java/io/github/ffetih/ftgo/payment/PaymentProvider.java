package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;

/**
 * The company that takes the money. It is not in our database and not in our transaction.
 *
 * <p>An exception means that we do not know what happened: maybe it has the money, and only the answer was lost. So
 * every method can be called again.
 */
interface PaymentProvider {

  /**
   * Announces a payment. No money moves yet, so it does no harm when an answer is lost and we announce it twice.
   *
   * @throws PaymentRefusedException if the provider will never take this
   * @return how the provider calls this payment. We save it before we charge, then we can always ask what became of it.
   */
  String open(String paymentId, Money amount);

  /**
   * Takes the money, but only once for one charge. If an earlier call has already done it, or if it waits for the
   * consumer, this one only says so.
   */
  ChargeResult charge(String chargeId, String cardToken);

  /** Makes sure that no money moves any more. The answer is PAID when it is too late for that. */
  ChargeResult close(String chargeId);

  /**
   * Gives all the money back, but only once for one charge.
   *
   * @throws PaymentRefusedException if the provider will never do it, for example when the bank argues about it
   */
  void refund(String chargeId);

}
