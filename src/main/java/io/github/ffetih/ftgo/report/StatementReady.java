package io.github.ffetih.ftgo.report;

import java.time.YearMonth;
import java.util.UUID;

/**
 * A statement can be fetched from {@link Statements}. The file is not in here, or every event would be as big as it.
 *
 * @param id of this announcement. Somebody can ask for the same statement again, then it has another one.
 */
public record StatementReady(UUID id, long restaurantId, YearMonth month, String zone) {
}
