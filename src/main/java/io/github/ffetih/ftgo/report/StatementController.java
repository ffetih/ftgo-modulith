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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;

/** The office sees all restaurants, a restaurant only its own. */
@RestController
@RequestMapping("/reports/restaurants/{restaurantId}/statement")
class StatementController {

  private final Statements statements;

  private final StatementAnnouncer announcer;

  private final Restaurants restaurants;

  StatementController(Statements statements, StatementAnnouncer announcer, Restaurants restaurants) {
    this.statements = statements;
    this.announcer = announcer;
    this.restaurants = restaurants;
  }

  @Operation(summary = "What a restaurant has earned in a month, as PDF")
  @GetMapping(produces = MediaType.APPLICATION_PDF_VALUE)
  @PreAuthorize("hasAnyRole('admin', 'restaurant')")
  ResponseEntity<byte[]> statement(
      @PathVariable("restaurantId") long restaurantId,
      @Parameter(schema = @Schema(type = "string", example = "2026-12")) @RequestParam("month") YearMonth month,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone,
      HttpServletRequest request) {
    check(restaurantId, request);
    var file = ContentDisposition.attachment().filename("statement-%d-%s.pdf".formatted(restaurantId, month)).build();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, file.toString())
        .contentType(MediaType.APPLICATION_PDF)
        .body(statements.pdf(restaurantId, month, TimeZones.named(zone)));
  }

  @Operation(summary = "Send the statement of a month to the restaurant, also again")
  @PostMapping("/mail")
  @PreAuthorize("hasAnyRole('admin', 'restaurant')")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void send(
      @PathVariable("restaurantId") long restaurantId,
      @Parameter(schema = @Schema(type = "string", example = "2026-12")) @RequestParam("month") YearMonth month,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone,
      HttpServletRequest request) {
    check(restaurantId, request);
    announcer.announce(restaurantId, month, TimeZones.named(zone));
  }

  private void check(long restaurantId, HttpServletRequest request) {
    if (!request.isUserInRole("admin") && !restaurants.isManager(restaurantId, request.getRemoteUser())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    try {
      restaurants.get(restaurantId);
    } catch (RestaurantNotFoundException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage(), e);
    }
  }

}
