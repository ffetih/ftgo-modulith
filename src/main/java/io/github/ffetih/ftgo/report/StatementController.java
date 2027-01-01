package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.restaurant.RestaurantNotFoundException;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.YearMonth;

@RestController
class StatementController {

  private final ReportRepository repository;

  private final Restaurants restaurants;

  private final StatementPdf pdf;

  StatementController(ReportRepository repository, Restaurants restaurants, StatementPdf pdf) {
    this.repository = repository;
    this.restaurants = restaurants;
    this.pdf = pdf;
  }

  /** The office sees all restaurants, a restaurant only its own. */
  @Operation(summary = "What a restaurant has earned in a month, as PDF")
  @GetMapping(path = "/reports/restaurants/{restaurantId}/statement", produces = MediaType.APPLICATION_PDF_VALUE)
  @PreAuthorize("hasAnyRole('admin', 'restaurant')")
  ResponseEntity<byte[]> statement(
      @PathVariable("restaurantId") long restaurantId,
      @Parameter(schema = @Schema(type = "string", example = "2026-12")) @RequestParam("month") YearMonth month,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone,
      HttpServletRequest request) {
    var place = TimeZones.named(zone);
    if (!request.isUserInRole("admin") && !restaurants.isManager(restaurantId, request.getRemoteUser())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    var statement = repository.statement(restaurantId, month.atDay(1).atStartOfDay(place).toInstant(),
        month.plusMonths(1).atDay(1).atStartOfDay(place).toInstant());
    var file = ContentDisposition.attachment().filename("statement-%d-%s.pdf".formatted(restaurantId, month)).build();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, file.toString())
        .contentType(MediaType.APPLICATION_PDF)
        .body(pdf.draw(nameOf(restaurantId), month, place, statement, Instant.now()));
  }

  private String nameOf(long restaurantId) {
    try {
      return restaurants.get(restaurantId).name();
    } catch (RestaurantNotFoundException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage(), e);
    }
  }

}
