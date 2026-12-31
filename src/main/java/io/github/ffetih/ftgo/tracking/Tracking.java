package io.github.ffetih.ftgo.tracking;

import java.time.Instant;
import java.util.List;

/**
 * All that has happened with one order. We always send the whole picture and never only the news. So it does not matter
 * when a browser was away for a moment: with the next message it knows everything again.
 *
 * @param finished nothing more will happen, the browser can stop listening
 */
record Tracking(long orderId, boolean finished, List<Entry> steps) {

  static Tracking of(long orderId, List<Entry> steps) {
    var known = steps.stream().map(Entry::step).toList();
    var finished = known.contains(Step.DELIVERED)
        || known.contains(Step.PAYMENT_DECLINED)
        || known.contains(Step.CANCELLED) && (!known.contains(Step.PAID) || known.contains(Step.MONEY_BACK));
    return new Tracking(orderId, finished, steps);
  }

  /**
   * @param detail depends on the step: the restaurant, the courier, the page of the bank, or when the food is ready
   */
  record Entry(Step step, String detail, Instant at) {
  }

}
