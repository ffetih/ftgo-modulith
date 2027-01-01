package io.github.ffetih.ftgo.report;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneId;

final class TimeZones {

  private TimeZones() {
  }

  /** Only names: for PostgreSQL, "+03:00" is a place in the west. */
  static ZoneId named(String zone) {
    if (!ZoneId.getAvailableZoneIds().contains(zone)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This is not a time zone, try Europe/Istanbul");
    }
    return ZoneId.of(zone);
  }

}
