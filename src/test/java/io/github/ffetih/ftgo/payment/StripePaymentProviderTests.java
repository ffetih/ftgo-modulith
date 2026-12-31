package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.payment.ChargeResult.Outcome;
import io.github.ffetih.ftgo.payment.FakeStripe.Trouble;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Talks over real HTTP, without Spring Boot. */
class StripePaymentProviderTests {

  private static final String GOOD_CARD = "pm_card_visa";

  private final FakeStripe stripe = FakeStripe.start();

  private final PaymentProvider provider = provider("sk_test_fake");

  @AfterEach
  void stop() {
    stripe.close();
  }

  @Test
  void takesTheMoney() {
    var id = provider.open("1", Money.of("21.50"));

    assertThat(stripe.intent(id).attempts).as("only announced").isZero();
    assertThat(provider.charge(id, GOOD_CARD)).isEqualTo(ChargeResult.PAID);
    assertThat(stripe.intent(id).amount).isEqualTo(2150);
    assertThat(stripe.intent(id).currency).isEqualTo("usd");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "pm_card_visa_chargeDeclined",
      "pm_card_visa_chargeDeclinedInsufficientFunds",
      "no card at all"})
  void saysNoWhenTheCardIsNotGood(String card) {
    var id = provider.open("1", Money.of("21.50"));

    assertThat(provider.charge(id, card)).isEqualTo(ChargeResult.NOT_PAID);
  }

  @ParameterizedTest
  @EnumSource(names = {"NO_ANSWER", "ERROR_500"})
  void takesTheMoneyOnlyOnceWhenTheAnswerIsLost(Trouble trouble) {
    var id = provider.open("1", Money.of("21.50"));

    stripe.nextTime(trouble);
    assertThatThrownBy(() -> provider.charge(id, GOOD_CARD)).isInstanceOf(RestClientException.class);

    assertThat(provider.charge(id, GOOD_CARD)).isEqualTo(ChargeResult.PAID);
    assertThat(stripe.intent(id).attempts).isEqualTo(1);
  }

  @Test
  void staysDeclinedWhenTheAnswerIsLost() {
    var id = provider.open("1", Money.of("21.50"));

    stripe.nextTime(Trouble.NO_ANSWER);
    assertThatThrownBy(() -> provider.charge(id, "pm_card_visa_chargeDeclined"))
        .isInstanceOf(RestClientException.class);

    assertThat(provider.charge(id, "pm_card_visa_chargeDeclined")).isEqualTo(ChargeResult.NOT_PAID);
    assertThat(stripe.intent(id).attempts).isEqualTo(1);
  }

  @Test
  void sendsTheConsumerToHisBank() {
    var id = provider.open("1", Money.of("21.50"));

    var result = provider.charge(id, "pm_card_threeDSecure2Required");

    assertThat(result.outcome()).isEqualTo(Outcome.NEEDS_CONFIRMATION);
    assertThat(result.confirmationUrl()).startsWith(stripe.url());
    assertThat(provider.charge(id, "pm_card_threeDSecure2Required")).as("asked again").isEqualTo(result);
    assertThat(stripe.intent(id).attempts).isEqualTo(1);
  }

  @Test
  void closesOnlyWhatIsNotPaid() {
    var waiting = provider.open("1", Money.of("21.50"));
    provider.charge(waiting, "pm_card_threeDSecure2Required");
    assertThat(provider.close(waiting)).isEqualTo(ChargeResult.NOT_PAID);
    assertThat(stripe.intent(waiting).status).isEqualTo("canceled");
    assertThat(provider.close(waiting)).as("closed again").isEqualTo(ChargeResult.NOT_PAID);

    var paid = provider.open("2", Money.of("21.50"));
    provider.charge(paid, GOOD_CARD);
    assertThat(provider.close(paid)).isEqualTo(ChargeResult.PAID);
  }

  @ParameterizedTest
  @EnumSource(names = {"NO_ANSWER", "ERROR_500"})
  void givesTheMoneyBackOnlyOnceWhenTheAnswerIsLost(Trouble trouble) {
    var id = provider.open("1", Money.of("21.50"));
    provider.charge(id, GOOD_CARD);

    stripe.nextTime(trouble);
    assertThatThrownBy(() -> provider.refund(id)).isInstanceOf(RestClientException.class);
    provider.refund(id);

    assertThat(stripe.intent(id).refunds).isEqualTo(1);
  }

  @Test
  void saysWhenAskingAgainMakesNoSense() {
    assertThatThrownBy(() -> provider.open("1", Money.of("0.49")))
        .isInstanceOf(PaymentRefusedException.class)
        .hasMessage("amount_too_small");

    var id = provider.open("1", Money.of("21.50"));
    provider.charge(id, GOOD_CARD);
    stripe.intent(id).disputed = true;
    assertThatThrownBy(() -> provider.refund(id))
        .isInstanceOf(PaymentRefusedException.class)
        .hasMessage("charge_disputed");
  }

  @Test
  void worksOnlyWithATestKey() {
    assertThatThrownBy(() -> provider("sk_live_123")).isInstanceOf(IllegalArgumentException.class);
  }

  private PaymentProvider provider(String key) {
    var properties = new StripeProperties(key, "", stripe.url(), "http://localhost/return", "usd");
    return new StripePaymentProvider(properties, RestClient.builder());
  }

}
