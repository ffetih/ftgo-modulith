package io.github.ffetih.ftgo.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTests {

  @Test
  void isTheSameWithAndWithoutTheLastZero() {
    assertThat(Money.of("12.5")).isEqualTo(Money.of("12.50"));
  }

  @Test
  void refusesPartsOfACent() {
    assertThatThrownBy(() -> Money.of("0.001")).isInstanceOf(ArithmeticException.class);
  }

  @Test
  void addsAndMultiplies() {
    assertThat(Money.of("12.50").times(3).plus(Money.of("0.10"))).isEqualTo(Money.of("37.60"));
  }

  @Test
  void isNotMoreThanTheSameAmount() {
    assertThat(Money.of("10").isMoreThan(Money.of("10.00"))).isFalse();
    assertThat(Money.of("10.01").isMoreThan(Money.of("10.00"))).isTrue();
  }

}
