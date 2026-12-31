package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;

/**
 * The company that takes the money. It is not in our database and not in our transaction.
 *
 * <p>An exception means that we do not know what happened: maybe it has the money, and only the answer was lost. So we
 * ask again with the same key, and the provider does the same thing only once for one key.
 */
interface PaymentProvider {

  Charge charge(String key, String cardToken, Money amount);

  void refund(String key, String chargeId, Money amount);

}
