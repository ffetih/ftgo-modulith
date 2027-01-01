package io.github.ffetih.ftgo.notification;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

/**
 * @param recipient null when the restaurant has not told us its address
 * @param problem   why the other side does not take it
 */
record StatementMail(UUID id, long restaurantId, String restaurantName, YearMonth month, String zone, String recipient,
    State state, Instant createdAt, Instant sentAt, String problem) {

  enum State {

    WAITING, SENT,

    /** The address is wrong. To try it again makes no sense. */
    REFUSED,

    NO_ADDRESS

  }

}
