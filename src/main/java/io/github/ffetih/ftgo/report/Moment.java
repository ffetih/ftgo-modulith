package io.github.ffetih.ftgo.report;

import java.util.Locale;

/** What can happen with an order. Each one has its own column. */
enum Moment {

  PAID, DECLINED, ACCEPTED, READY, COURIER_FOUND, PICKED_UP, DELIVERED, CANCELLED, REFUND_REFUSED;

  String column() {
    return name().toLowerCase(Locale.ROOT) + "_at";
  }

}
