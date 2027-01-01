package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.report.ReportRepository.Statement;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Draws the statement with JasperReports. How it looks is in reports/statement.jrxml. */
@Component
class StatementPdf {

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);

  private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US);

  private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("MMMM d, yyyy, HH:mm", Locale.US);

  private final JasperReport report;

  /** Once, at the start: a mistake in the file shows up now, and not when somebody wants a statement. */
  StatementPdf() throws IOException, JRException {
    try (var file = getClass().getResourceAsStream("/reports/statement.jrxml")) {
      report = JasperCompileManager.compileReport(file);
    }
  }

  byte[] draw(String restaurantName, YearMonth month, ZoneId zone, Statement statement, Instant now) {
    var rows = new ArrayList<Map<String, ?>>();
    for (var line : statement.lines()) {
      rows.add(Map.of(
          "time", TIME.format(line.at().atZone(zone)),
          "order", "#" + line.orderId(),
          "amount", money(line.total())));
    }
    var total = statement.lines().stream().map(ReportRepository.Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    var texts = new HashMap<String, Object>(Map.of(
        "restaurant", restaurantName,
        "month", MONTH.format(month),
        "count", String.valueOf(rows.size()),
        "total", money(total),
        "cancelled", String.valueOf(statement.cancelled()),
        "created", "Created on " + CREATED.format(now.atZone(zone)) + ", all times in " + zone.getId()));
    try {
      return JasperExportManager.exportReportToPdf(
          JasperFillManager.fillReport(report, texts, new JRMapCollectionDataSource(rows)));
    } catch (JRException e) {
      throw new IllegalStateException("Could not draw the statement", e);
    }
  }

  private static String money(BigDecimal amount) {
    return NumberFormat.getCurrencyInstance(Locale.US).format(amount);
  }

}
