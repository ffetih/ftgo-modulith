package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.UUID;

@Entity
@Table(schema = "payments", name = "payments")
class Payment {

  @Id
  private UUID id;

  /** Empty as long as it is not saved. This is how Spring Data sees that it is new, because we set the id ourselves. */
  @Version
  private Long version;

  private long reference;

  @Embedded
  private Money amount;

  private String cardToken;

  @Enumerated(EnumType.STRING)
  private PaymentState state;

  /** How the provider calls it. */
  private String chargeId;

  protected Payment() {
  }

  Payment(long reference, Money amount, String cardToken) {
    this.id = UUID.randomUUID();
    this.reference = reference;
    this.amount = amount;
    this.cardToken = cardToken;
    this.state = PaymentState.REQUESTED;
  }

  /** Takes the answer of the provider. The same answer can come twice, then the second one changes nothing. */
  void charged(Charge charge) {
    if (state != PaymentState.REQUESTED && state != PaymentState.CANCELLING) {
      return;
    }
    if (!charge.paid()) {
      state = PaymentState.DECLINED;
      return;
    }
    state = state == PaymentState.REQUESTED ? PaymentState.PAID : PaymentState.REFUNDING;
    chargeId = charge.id();
  }

  void cancel() {
    if (state == PaymentState.REQUESTED) {
      state = PaymentState.CANCELLING;
    } else if (state == PaymentState.PAID) {
      state = PaymentState.REFUNDING;
    }
  }

  void refunded() {
    if (state == PaymentState.REFUNDING) {
      state = PaymentState.REFUNDED;
    }
  }

  UUID getId() {
    return id;
  }

  long getReference() {
    return reference;
  }

  Money getAmount() {
    return amount;
  }

  String getCardToken() {
    return cardToken;
  }

  PaymentState getState() {
    return state;
  }

  String getChargeId() {
    return chargeId;
  }

}
