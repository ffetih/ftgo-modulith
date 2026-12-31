package io.github.ffetih.ftgo.shared;

import jakarta.persistence.Embeddable;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * An amount in the one currency of the application. It always has two decimals, so 12.5 and 12.50 are equal, and an
 * amount like 0.001 is refused instead of rounded.
 */
@Embeddable
public record Money(BigDecimal amount) {

  public static final Money ZERO = Money.of("0");

  public Money {
    amount = amount.setScale(2, RoundingMode.UNNECESSARY);
  }

  public static Money of(String amount) {
    return new Money(new BigDecimal(amount));
  }

  public Money plus(Money other) {
    return new Money(amount.add(other.amount));
  }

  public Money times(int quantity) {
    return new Money(amount.multiply(BigDecimal.valueOf(quantity)));
  }

  public boolean isMoreThan(Money other) {
    return amount.compareTo(other.amount) > 0;
  }

}
