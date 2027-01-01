package io.github.ffetih.ftgo.report;

import io.github.ffetih.ftgo.report.ReportRepository.CourierNumbers;
import io.github.ffetih.ftgo.report.ReportRepository.Day;
import io.github.ffetih.ftgo.report.ReportRepository.RefusedRefund;
import io.github.ffetih.ftgo.report.ReportRepository.RestaurantNumbers;
import io.github.ffetih.ftgo.report.ReportRepository.StuckEvent;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/reports")
class ReportController {

  /** A listener needs less than a second. After a minute it has failed, or it waits for its next chance. */
  private static final Duration NORMAL = Duration.ofMinutes(1);

  private final ReportRepository repository;

  ReportController(ReportRepository repository) {
    this.repository = repository;
  }

  /** The first one is today. A day starts at midnight where the reader is, so the page sends its time zone. */
  @Operation(summary = "The numbers of the last days, today first")
  @GetMapping("/days")
  @PreAuthorize("hasRole('admin')")
  List<Day> days(
      @RequestParam(name = "days", defaultValue = "14") @Min(1) @Max(90) int days,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone) {
    var place = TimeZones.named(zone);
    var today = LocalDate.now(place);
    return repository.days(today.minusDays(days - 1), today, place);
  }

  @Operation(summary = "The numbers of each restaurant in the last days")
  @GetMapping("/restaurants")
  @PreAuthorize("hasRole('admin')")
  List<RestaurantNumbers> restaurants(
      @RequestParam(name = "days", defaultValue = "30") @Min(1) @Max(90) int days,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone) {
    var place = TimeZones.named(zone);
    return repository.restaurants(LocalDate.now(place).minusDays(days - 1).atStartOfDay(place).toInstant());
  }

  @Operation(summary = "What each courier has brought in the last days, and how fast")
  @GetMapping("/couriers")
  @PreAuthorize("hasRole('admin')")
  List<CourierNumbers> couriers(
      @RequestParam(name = "days", defaultValue = "30") @Min(1) @Max(90) int days,
      @RequestParam(name = "zone", defaultValue = "UTC") String zone) {
    var place = TimeZones.named(zone);
    return repository.couriers(LocalDate.now(place).minusDays(days - 1).atStartOfDay(place).toInstant());
  }

  @Operation(summary = "The orders that have not ended yet, and for whom they wait")
  @GetMapping("/open-orders")
  @PreAuthorize("hasRole('admin')")
  List<OpenOrder> openOrders() {
    return repository.open(Instant.now());
  }

  @Operation(summary = "What needs a person")
  @GetMapping("/problems")
  @PreAuthorize("hasRole('admin')")
  Problems problems() {
    return new Problems(repository.refusedRefunds(), repository.eventsOlderThan(Instant.now().minus(NORMAL)));
  }

  /** We only remember it. The money itself was sent in another way, for example by the bank. */
  @Operation(summary = "Somebody has taken care of a refused refund")
  @PostMapping("/refused-refunds/{orderId}/done")
  @PreAuthorize("hasRole('admin')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void refundDone(@PathVariable("orderId") long orderId, Principal user) {
    if (!repository.refundDone(orderId, user.getName(), Instant.now())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
  }

  record Problems(List<RefusedRefund> refusedRefunds, List<StuckEvent> stuckEvents) {
  }

}
