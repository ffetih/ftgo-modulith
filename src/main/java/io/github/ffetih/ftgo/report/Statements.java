package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.restaurant.Restaurants;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;

/** What a restaurant has earned in a month, for the page and for other modules. */
@Service
public class Statements {

  private final ReportRepository repository;

  private final Restaurants restaurants;

  private final StatementPdf pdf;

  Statements(ReportRepository repository, Restaurants restaurants, StatementPdf pdf) {
    this.repository = repository;
    this.restaurants = restaurants;
    this.pdf = pdf;
  }

  /**
   * @param zone where the month starts and ends at midnight
   * @throws io.github.ffetih.ftgo.restaurant.RestaurantNotFoundException if there is no such restaurant
   */
  public byte[] pdf(long restaurantId, YearMonth month, ZoneId zone) {
    var name = restaurants.get(restaurantId).name();
    var statement = repository.statement(restaurantId, start(month, zone), start(month.plusMonths(1), zone));
    return pdf.draw(name, month, zone, statement, Instant.now());
  }

  static Instant start(YearMonth month, ZoneId zone) {
    return month.atDay(1).atStartOfDay(zone).toInstant();
  }

}
