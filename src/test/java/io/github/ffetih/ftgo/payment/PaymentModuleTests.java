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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Starts only this module. The test decides what the provider answers. */
@ApplicationModuleTest
@Import(TestDatabase.class)
class PaymentModuleTests {

  private static final Money AMOUNT = Money.of("21.50");

  private static final Charge PAID = new Charge("ch_1", true);

  private static final Charge DECLINED = new Charge("ch_1", false);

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
  }

  @Test
  void tellsThatTheMoneyIsThere(Scenario scenario) {
    when(provider.charge(anyString(), eq("card"), eq(AMOUNT))).thenReturn(PAID);

    scenario.stimulate(() -> payments.request(1, AMOUNT, "card"))
        .andWaitForEventOfType(PaymentReceived.class)
        .toArriveAndVerify(event -> assertThat(event.reference()).isEqualTo(1));
    // the event is there a moment before the commit
    waitForState(PaymentState.PAID);
  }

  @Test
  void tellsThatTheCardIsDeclined(Scenario scenario) {
    when(provider.charge(anyString(), any(), any())).thenReturn(DECLINED);

    scenario.stimulate(() -> payments.request(1, AMOUNT, "card"))
        .andWaitForEventOfType(PaymentDeclined.class)
        .toArriveAndVerify(event -> assertThat(event.reference()).isEqualTo(1));
    waitForState(PaymentState.DECLINED);
  }

  @Test
  void asksAgainWithTheSameKeyWhenTheAnswerIsLost() {
    when(provider.charge(anyString(), any(), any())).thenThrow(new IllegalStateException("timeout")).thenReturn(PAID);

    payments.request(1, AMOUNT, "card");
    await().untilAsserted(() -> {
      failedEvents.resubmit(ResubmissionOptions.defaults());
      assertThat(stateOf(1)).isEqualTo(PaymentState.PAID);
    });

    var key = "charge-" + repository.findByReference(1).orElseThrow().getId();
    verify(provider, times(2)).charge(key, "card", AMOUNT);
  }

  @Test
  void givesTheMoneyBackOnlyOnce() {
    when(provider.charge(anyString(), any(), any())).thenReturn(PAID);
    payments.request(1, AMOUNT, "card");
    waitForState(PaymentState.PAID);

    payments.cancel(1);
    waitForState(PaymentState.REFUNDED);
    payments.cancel(1);

    assertThat(stateOf(1)).isEqualTo(PaymentState.REFUNDED);
    verify(provider, times(1)).refund(anyString(), eq("ch_1"), eq(AMOUNT));
  }

  @Test
  void givesTheMoneyBackWhenItComesAfterTheCancel() throws Exception {
    var asked = new CountDownLatch(1);
    var answer = new CountDownLatch(1);
    when(provider.charge(anyString(), any(), any())).thenAnswer(call -> {
      asked.countDown();
      answer.await(10, TimeUnit.SECONDS);
      return PAID;
    });

    payments.request(1, AMOUNT, "card");
    assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
    // the provider is still thinking
    payments.cancel(1);
    assertThat(stateOf(1)).isEqualTo(PaymentState.CANCELLING);
    verify(provider, never()).refund(any(), any(), any());
    answer.countDown();

    waitForState(PaymentState.REFUNDED);
    verify(provider).refund(anyString(), eq("ch_1"), eq(AMOUNT));
  }

  @Test
  void givesNothingBackWhenTheCardWasDeclined() {
    when(provider.charge(anyString(), any(), any())).thenReturn(DECLINED);
    payments.request(1, AMOUNT, "card");
    waitForState(PaymentState.DECLINED);

    payments.cancel(1);

    assertThat(stateOf(1)).isEqualTo(PaymentState.DECLINED);
    verify(provider, never()).refund(any(), any(), any());
  }

  private void waitForState(PaymentState state) {
    await().untilAsserted(() -> assertThat(stateOf(1)).isEqualTo(state));
  }

  private PaymentState stateOf(long reference) {
    return repository.findByReference(reference).orElseThrow().getState();
  }

}
