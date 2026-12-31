package io.github.ffetih.ftgo.shared;

import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Where a restaurant is, and later where an order goes. */
@Embeddable
public record Address(
    @NotBlank @Size(max = 200) String street1,
    @Size(max = 200) String street2,
    @NotBlank @Size(max = 100) String city,
    @Size(max = 100) String state,
    @NotBlank @Size(max = 20) String zip) {
}
