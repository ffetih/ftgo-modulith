package io.github.ffetih.ftgo.order;

import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;

/** One item of an order. The name and the price are copies: they stay as they were when the consumer ordered. */
@Embeddable
record OrderLine(
    String menuItemId,
    String name,
    @Embedded @AttributeOverride(name = "amount", column = @Column(name = "price")) Money price,
    int quantity) {

  Money total() {
    return price.times(quantity);
  }

}
