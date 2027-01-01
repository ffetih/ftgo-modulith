package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Somebody else writes the same payment in the same moment. This needs exact timing, so nothing here is real. */
class ProviderCallsTests {

  private static final OptimisticLockingFailureException TOO_LATE = new OptimisticLockingFailureException("too late");

  private final PaymentRepository repository = mock();

  private final PaymentProvider provider = mock();

  private final PaymentResults results = mock();

  private final ProviderCalls calls = new ProviderCalls(repository, provider, results);

  private final Payment payment = new Payment(1, Money.of("21.50"), "card", "ada");

  @BeforeEach
  void isAnnounced() {
    payment.opened("pi_1");
    when(repository.findById(payment.getId())).thenReturn(Optional.of(payment));
  }

  @Test
  void writesAgainButAsksTheProviderOnlyOnce() {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);
    doThrow(TOO_LATE).doNothing().when(results).charged(payment.getId(), ChargeResult.PAID);

    calls.on(ChargeRequested.of(payment));

    verify(results, times(2)).charged(payment.getId(), ChargeResult.PAID);
    verify(provider, times(1)).charge("pi_1", "card");
  }

  @Test
  void asksNobodyWhenItIsAlreadyOver() {
    payment.charged(ChargeResult.PAID, Instant.now());

    calls.on(ChargeRequested.of(payment));

    verifyNoInteractions(provider, results);
  }

  @Test
  void leavesItToTheNextTryWhenItNeverWorks() {
    when(provider.charge("pi_1", "card")).thenReturn(ChargeResult.PAID);
    doThrow(TOO_LATE).when(results).charged(payment.getId(), ChargeResult.PAID);

    assertThatThrownBy(() -> calls.on(ChargeRequested.of(payment))).isSameAs(TOO_LATE);
  }

}
