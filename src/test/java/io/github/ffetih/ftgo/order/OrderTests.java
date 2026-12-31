package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Address;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of the order, without Spring and without a database. */
class OrderTests {

  private static final Instant NOW = Instant.parse("2027-01-01T18:00:00Z");

  private static final Instant LATER = NOW.plusSeconds(1800);

  private final Order order = new Order(1, 1, "Ocakbasi", new Address("Istiklal 1", null, "Istanbul", null, "34430"), List.of(
      new OrderLine("1", "Lentil soup", Money.of("4.50"), 2),
      new OrderLine("2", "Adana kebab", Money.of("12.50"), 1)), NOW);

  @Test
  void addsUpItsLines() {
    assertThat(order.getTotal()).isEqualTo(Money.of("21.50"));
  }

  @Test
  void goesFromPaymentToReady() {
    assertThat(order.getState()).isEqualTo(OrderState.AWAITING_PAYMENT);
    order.paid();
    assertThat(order.getState()).isEqualTo(OrderState.PLACED);
    order.accept(LATER);
    assertThat(order.getState()).isEqualTo(OrderState.ACCEPTED);
    assertThat(order.getReadyBy()).isEqualTo(LATER);
    order.startPreparing();
    assertThat(order.getState()).isEqualTo(OrderState.PREPARING);
    order.finishPreparing();
    assertThat(order.getState()).isEqualTo(OrderState.READY);
  }

  @Test
  void goesToTheRestaurantOnlyWhenItIsPaid() {
    assertThatThrownBy(() -> order.accept(LATER)).isInstanceOf(WrongOrderStateException.class);
    order.paymentDeclined();
    assertThatThrownBy(() -> order.accept(LATER)).isInstanceOf(WrongOrderStateException.class);
  }

  @Test
  void leavesNoStateOut() {
    order.paid();
    assertThatThrownBy(order::startPreparing).isInstanceOf(WrongOrderStateException.class);
    assertThatThrownBy(order::finishPreparing).isInstanceOf(WrongOrderStateException.class);
    assertThat(order.getState()).isEqualTo(OrderState.PLACED);
  }

  @Test
  void keepsTheFirstTimeWhenItIsAcceptedTwice() {
    order.paid();
    order.accept(LATER);

    assertThatThrownBy(() -> order.accept(LATER.plusSeconds(60))).isInstanceOf(WrongOrderStateException.class);
    assertThat(order.getReadyBy()).isEqualTo(LATER);
  }

  @Test
  void canBeCancelledUntilTheKitchenStarts() {
    order.paid();
    order.accept(LATER);
    order.cancel();

    assertThat(order.getState()).isEqualTo(OrderState.CANCELLED);
    assertThatThrownBy(order::startPreparing).isInstanceOf(WrongOrderStateException.class);
  }

  @Test
  void cannotBeCancelledAfterThat() {
    order.paid();
    order.accept(LATER);
    order.startPreparing();

    assertThatThrownBy(order::cancel)
        .isInstanceOf(WrongOrderStateException.class)
        .hasMessage("Cannot cancel an order that is PREPARING");
  }

}
