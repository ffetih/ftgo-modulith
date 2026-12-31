package io.github.ffetih.ftgo.restaurant;

import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;

/** One line of a menu. The restaurant chooses the id, it is unique only inside its own menu. */
@Embeddable
public record MenuItem(
    String id,
    String name,
    @Embedded @AttributeOverride(name = "amount", column = @Column(name = "price")) Money price) {
}
