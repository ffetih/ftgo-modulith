package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Starts only this module. The test decides what the provider answers. */
@ApplicationModuleTest
@Import(TestDatabase.class)
class PaymentModuleTests {

  private static final Money AMOUNT = Money.of("21.50");

  @MockitoBean
  private PaymentProvider provider;

  @Autowired
  private Payments payments;

  @Autowired
  private PaymentRepository repository;

  @Autowired
  private FailedEventPublications failedEvents;

  @BeforeEach
  void startWithNothing() {
    repository.deleteAll();
    when(provider.open(anyString(), eq(AMOUNT))).thenReturn("pi_1");
  }

  @Test
  void tellsThatTheMoneyIsThere(Scenario scenario) {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);

    scenario.stimulate(() -> payments.request(1, AMOUNT, "card", "ada"))
        .andWaitForEventOfType(PaymentReceived.class)
        .toArriveAndVerify(event -> assertThat(event.reference()).isEqualTo(1));
    // the event is there a moment before the commit
    waitForState(PaymentState.PAID);
    assertThat(repository.findByReference(1).orElseThrow().getCardToken()).as("nobody needs it now").isNull();
  }

  @Test
  void tellsThatTheCardIsDeclined(Scenario scenario) {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.NOT_PAID);

    scenario.stimulate(() -> payments.request(1, AMOUNT, "card", "ada"))
        .andWaitForEventOfType(PaymentDeclined.class)
        .toArriveAndVerify(event -> assertThat(event.reference()).isEqualTo(1));
    waitForState(PaymentState.DECLINED);
  }

  @Test
  void asksForTheSameChargeAgainWhenTheAnswerIsLost() {
    when(provider.charge("pi_1", "card")).thenThrow(new IllegalStateException("timeout")).thenReturn(ChargeResult.PAID);

    payments.request(1, AMOUNT, "card", "ada");
    await().untilAsserted(() -> {
      failedEvents.resubmit(ResubmissionOptions.defaults());
      assertThat(stateOf(1)).isEqualTo(PaymentState.PAID);
    });

    verify(provider, times(1)).open(anyString(), any());
    verify(provider, times(2)).charge("pi_1", "card");
  }

  @Test
  void givesTheMoneyBackOnlyOnce() {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);
    payments.request(1, AMOUNT, "card", "ada");
    waitForState(PaymentState.PAID);

    payments.cancel(1);
    waitForState(PaymentState.REFUNDED);
    payments.cancel(1);

    assertThat(stateOf(1)).isEqualTo(PaymentState.REFUNDED);
    verify(provider, times(1)).refund("pi_1");
  }

  @Test
  void givesTheMoneyBackWhenItComesAfterTheCancel() throws Exception {
    var asked = new CountDownLatch(1);
    var answer = new CountDownLatch(1);
    when(provider.charge("pi_1", "card")).thenAnswer(call -> {
      asked.countDown();
      answer.await(10, TimeUnit.SECONDS);
      return ChargeResult.PAID;
    });

    payments.request(1, AMOUNT, "card", "ada");
    assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
    // the provider is still thinking
    payments.cancel(1);
    assertThat(stateOf(1)).isEqualTo(PaymentState.CANCELLING);
    verify(provider, never()).refund(any());
    answer.countDown();

    waitForState(PaymentState.REFUNDED);
    verify(provider).refund("pi_1");
  }

  @Test
  void givesNothingBackWhenTheCardWasDeclined() {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.NOT_PAID);
    payments.request(1, AMOUNT, "card", "ada");
    waitForState(PaymentState.DECLINED);

    assertThat(payments.cancel(1)).isFalse();

    assertThat(stateOf(1)).isEqualTo(PaymentState.DECLINED);
    verify(provider, never()).refund(any());
  }

  @Test
  void declinesWhatTheProviderNeverTakes() {
    when(provider.open(anyString(), eq(AMOUNT))).thenThrow(new PaymentRefusedException("amount_too_small", null));

    payments.request(1, AMOUNT, "card", "ada");

    waitForState(PaymentState.DECLINED);
  }

  @Test
  void asksForTheRefundAgainWhenTheAnswerIsLost() {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);
    payments.request(1, AMOUNT, "card", "ada");
    waitForState(PaymentState.PAID);
    doThrow(new IllegalStateException("timeout")).doNothing().when(provider).refund("pi_1");

    payments.cancel(1);
    await().untilAsserted(() -> {
      failedEvents.resubmit(ResubmissionOptions.defaults());
      assertThat(stateOf(1)).isEqualTo(PaymentState.REFUNDED);
    });

    verify(provider, times(2)).refund("pi_1");
  }

  @Test
  void leavesARefusedRefundToAPerson(Scenario scenario) {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);
    payments.request(1, AMOUNT, "card", "ada");
    waitForState(PaymentState.PAID);
    doThrow(new PaymentRefusedException("charge_disputed", null)).when(provider).refund("pi_1");

    scenario.stimulate(() -> payments.cancel(1))
        .andWaitForEventOfType(PaymentRefundRefused.class)
        .toArriveAndVerify(event -> assertThat(event.reference()).isEqualTo(1));

    waitForState(PaymentState.REFUND_REFUSED);
  }

  private void waitForState(PaymentState state) {
    await().untilAsserted(() -> assertThat(stateOf(1)).isEqualTo(state));
  }

  private PaymentState stateOf(long reference) {
    return repository.findByReference(reference).orElseThrow().getState();
  }

}
