package io.github.ffetih.ftgo.restaurant;

import java.util.UUID;

/**
 * A restaurant has a new mail address, and somebody has to send a code there.
 *
 * @param codeId which code. The code itself is not here, because an event can stay in a table for a while.
 */
public record ContactConfirmationNeeded(UUID codeId, long restaurantId) {
}
