package io.github.ffetih.ftgo.report;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * An order that has not ended yet.
 *
 * @param waitsFor who has to do something now
 * @param since    so long already
 * @param late     somebody should call them
 */
record OpenOrder(long orderId, String restaurantName, BigDecimal total, Instant receivedAt, WaitsFor waitsFor,
    Instant since, Instant readyBy, boolean courierFound, boolean late) {

  enum WaitsFor {

    /** The consumer, or his bank. After 15 minutes we close the payment, so 20 are strange. */
    PAYMENT(Duration.ofMinutes(20)),

    /** Somebody has to accept it. */
    RESTAURANT(Duration.ofMinutes(10)),

    /** Here the restaurant has said how long. */
    KITCHEN(null),

    /** The food gets cold. */
    COURIER(Duration.ofMinutes(15)),

    /** The courier has it and is on the way. */
    DELIVERY(Duration.ofMinutes(45));

    private final Duration patience;

    WaitsFor(Duration patience) {
      this.patience = patience;
    }

  }

  static OpenOrder of(long orderId, String restaurantName, BigDecimal total, Times times, Instant now) {
    var waitsFor = times.waitsFor();
    var since = times.since(waitsFor);
    var end = waitsFor == WaitsFor.KITCHEN ? times.readyBy() : since.plus(waitsFor.patience);
    return new OpenOrder(orderId, restaurantName, total, times.received(), waitsFor, since, times.readyBy(),
        times.courierFound() != null, now.isAfter(end));
  }

  /** Only the first one is always there. */
  record Times(Instant received, Instant paid, Instant accepted, Instant readyBy, Instant ready, Instant courierFound,
      Instant pickedUp) {

    /** Looks from the end, because an earlier event can still be on its way to us. */
    private WaitsFor waitsFor() {
      if (pickedUp != null) {
        return WaitsFor.DELIVERY;
      }
      if (ready != null) {
        return WaitsFor.COURIER;
      }
      if (accepted != null) {
        return WaitsFor.KITCHEN;
      }
      return paid != null ? WaitsFor.RESTAURANT : WaitsFor.PAYMENT;
    }

    private Instant since(WaitsFor waitsFor) {
      return switch (waitsFor) {
        case PAYMENT -> received;
        case RESTAURANT -> paid;
        case KITCHEN -> accepted;
        case COURIER -> ready;
        case DELIVERY -> pickedUp;
      };
    }

  }

}
