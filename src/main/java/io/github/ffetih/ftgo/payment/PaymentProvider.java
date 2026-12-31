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
   * @return how the provider calls this payment. We save it before we charge, then we can always ask what became of it.
   */
  String open(String paymentId, Money amount);

  /**
   * Takes the money, but only once for one charge. If an earlier call has already taken it, this one only says so.
   *
   * @return false when the card is declined
   */
  boolean charge(String chargeId, String cardToken);

  /** Gives all the money back, but only once for one charge. */
  void refund(String chargeId);

}
