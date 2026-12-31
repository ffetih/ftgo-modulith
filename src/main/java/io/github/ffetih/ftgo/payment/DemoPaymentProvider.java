package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Takes no real money. It says yes to every card, but not to the token "declined". */
@Component
class DemoPaymentProvider implements PaymentProvider {

  private final Map<String, Charge> charges = new ConcurrentHashMap<>();

  @Override
  public Charge charge(String key, String cardToken, Money amount) {
    return charges.computeIfAbsent(key,
        k -> new Charge(UUID.randomUUID().toString(), !cardToken.equals("declined")));
  }

  @Override
  public void refund(String key, String chargeId, Money amount) {
    // there is nothing to give back
  }

}
