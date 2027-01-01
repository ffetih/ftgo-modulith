package io.github.ffetih.ftgo.payment;

import io.github.ffetih.ftgo.shared.Money;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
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

  /** Empty when it is over, because then nobody needs it any more. */
  private String cardToken;

  private String payerId;

  @Enumerated(EnumType.STRING)
  private PaymentState state;

  /** How the provider calls it. Empty until we have announced it there. */
  private String chargeId;

  /** The page of the bank where the consumer confirms the payment. */
  private String confirmationUrl;

  private Instant confirmBy;

  protected Payment() {
  }

  Payment(long reference, Money amount, String cardToken, String payerId) {
    this.id = UUID.randomUUID();
    this.reference = reference;
    this.amount = amount;
    this.cardToken = cardToken;
    this.payerId = payerId;
    this.state = PaymentState.REQUESTED;
  }

  /** Keeps the first id, also when the same event runs twice at the same time. */
  void opened(String chargeId) {
    if (this.chargeId == null) {
      this.chargeId = chargeId;
    }
  }

  /** Takes the answer of the provider. The same answer can come twice, then the second one changes nothing. */
  void charged(ChargeResult result, Instant confirmBy) {
    if (!state.isOpen()) {
      return;
    }
    switch (result.outcome()) {
      case PAID -> state = state == PaymentState.CANCELLING ? PaymentState.REFUNDING : PaymentState.PAID;
      case NOT_PAID -> state = state == PaymentState.CANCELLING ? PaymentState.CANCELLED : PaymentState.DECLINED;
      case NEEDS_CONFIRMATION -> {
        if (state == PaymentState.REQUESTED) {
          state = PaymentState.NEEDS_CONFIRMATION;
          this.confirmBy = confirmBy;
        }
        confirmationUrl = result.confirmationUrl();
      }
    }
    if (!state.isOpen()) {
      cardToken = null;
    }
  }

  void expire() {
    if (state == PaymentState.NEEDS_CONFIRMATION) {
      state = PaymentState.EXPIRING;
    }
  }

  void cancel() {
    if (state == PaymentState.PAID) {
      state = PaymentState.REFUNDING;
    } else if (state.isOpen()) {
      state = PaymentState.CANCELLING;
    }
  }

  void refunded() {
    if (state == PaymentState.REFUNDING) {
      state = PaymentState.REFUNDED;
    }
  }

  void refundRefused() {
    if (state == PaymentState.REFUNDING) {
      state = PaymentState.REFUND_REFUSED;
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

  String getPayerId() {
    return payerId;
  }

  PaymentState getState() {
    return state;
  }

  String getChargeId() {
    return chargeId;
  }

  String getConfirmationUrl() {
    return confirmationUrl;
  }

}
