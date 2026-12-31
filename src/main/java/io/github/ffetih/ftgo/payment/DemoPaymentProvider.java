package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;

/** For a start without Stripe. It takes no money, and says yes to every card but not to the token "declined". */
class DemoPaymentProvider implements PaymentProvider {

  @Override
  public String open(String paymentId, Money amount) {
    return "demo-" + paymentId;
  }

  @Override
  public ChargeResult charge(String chargeId, String cardToken) {
    return cardToken.equals("declined") ? ChargeResult.NOT_PAID : ChargeResult.PAID;
  }

  @Override
  public ChargeResult close(String chargeId) {
    return ChargeResult.NOT_PAID;
  }

  @Override
  public void refund(String chargeId) {
    // there is nothing to give back
  }

}
