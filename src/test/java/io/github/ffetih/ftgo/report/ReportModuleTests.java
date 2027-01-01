package io.github.ffetih.ftgo.report;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.courier.DeliveryArrived;
import io.github.ffetih.ftgo.order.OrderReceived;
import io.github.ffetih.ftgo.payment.PaymentReceived;
import io.github.ffetih.ftgo.report.OpenOrder.WaitsFor;
import io.github.ffetih.ftgo.restaurant.RestaurantDetails;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import io.github.ffetih.ftgo.shared.Money;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.PublishedEvents;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static io.github.ffetih.ftgo.TestUsers.admin;
import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/** Starts only this module. The test says what the other modules would say. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ReportModuleTests {

  private static final Instant START = Instant.parse("2027-01-01T18:00:00Z");

  private static final ZoneId UTC = ZoneId.of("UTC");

  @MockitoBean
  private Restaurants restaurants;

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private ReportRepository repository;

  @Autowired
  private StatementAnnouncer announcer;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private TransactionTemplate transaction;

  @BeforeEach
  void startWithNothing() {
    jdbc.sql("truncate reports.orders, reports.statements, events.event_publication").update();
  }

  @Test
  void hearsTheEventsInAnyOrder() {
    var day = LocalDate.parse("2027-01-01");
    publish(new DeliveryArrived(1, START.plusSeconds(1800)));
    await().untilAsserted(() -> assertThat(rows()).isEqualTo(1));
    // nobody knows yet when it came
    assertThat(repository.days(day, day, UTC).getFirst().numbers().orders()).isZero();

    publish(new PaymentReceived(1, START.plusSeconds(5)));
    publish(new OrderReceived(1, 7, "Ocakbasi", Money.of("21.50"), START));

    await().untilAsserted(() -> {
      var numbers = repository.days(day, day, UTC).getFirst().numbers();
      assertThat(numbers.orders()).isEqualTo(1);
      assertThat(numbers.delivered()).isEqualTo(1);
      assertThat(numbers.revenue()).isEqualByComparingTo("21.50");
      assertThat(numbers.averageMinutes()).isEqualByComparingTo("30");
    });
  }

  @Test
  void countsOnlyMoneyThatWeKeep() {
    order(1, 7, "10.00", START);
    repository.happened(1, Moment.PAID, START);
    order(2, 7, "20.00", START);
    repository.happened(2, Moment.PAID, START);
    repository.happened(2, Moment.CANCELLED, START);
    order(3, 7, "40.00", START);
    repository.happened(3, Moment.DECLINED, START);
    order(4, 8, "80.00", START);
    repository.happened(4, Moment.PAID, START);

    var day = repository.days(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-01"), UTC).getFirst().numbers();
    assertThat(List.of(day.orders(), day.delivered(), day.cancelled(), day.declined())).containsExactly(4L, 0L, 1L, 1L);
    assertThat(day.revenue()).isEqualByComparingTo("90.00");
    assertThat(day.averageMinutes()).isNull();

    assertThat(repository.restaurants(START))
        .extracting(it -> it.restaurantId(), it -> it.numbers().orders(), it -> it.numbers().revenue().toPlainString())
        .containsExactly(tuple(8L, 1L, "80.00"), tuple(7L, 3L, "10.00"));
    assertThat(repository.restaurants(START.plusSeconds(1))).isEmpty();
  }

  @Test
  void knowsHowLongTheFoodWaitsForACourier() {
    delivered(1, 5, "Carl", Duration.ofMinutes(4), Duration.ofMinutes(20));
    delivered(2, 5, "Carl", Duration.ofMinutes(8), Duration.ofMinutes(30));
    delivered(3, 6, "Carl", Duration.ofMinutes(1), Duration.ofMinutes(10));
    // still on the way
    order(4, 7, "10.00", START);
    repository.courierFound(4, 6, "Carl", START);
    repository.happened(4, Moment.PICKED_UP, START);

    // two people can have the same name
    assertThat(repository.couriers(START))
        .extracting(it -> it.courierId(), it -> it.delivered(), it -> it.foodWaitedMinutes().intValue(),
            it -> it.onTheWayMinutes().intValue())
        .containsExactly(tuple(5L, 2L, 6, 25), tuple(6L, 1L, 1, 10));
  }

  @Test
  void startsTheDayWhereTheReaderIs() {
    // in Istanbul it is already half past one in the new year
    order(1, 7, "10.00", Instant.parse("2026-12-31T22:30:00Z"));
    var first = LocalDate.parse("2026-12-30");
    var last = LocalDate.parse("2027-01-01");

    assertThat(repository.days(first, last, UTC)).extracting(it -> it.day().toString(), it -> it.numbers().orders())
        .containsExactly(tuple("2027-01-01", 0L), tuple("2026-12-31", 1L), tuple("2026-12-30", 0L));
    assertThat(repository.days(first, last, ZoneId.of("Europe/Istanbul")))
        .extracting(it -> it.numbers().orders()).containsExactly(1L, 0L, 0L);
  }

  @Test
  void showsForWhomAnOrderWaits() {
    order(1, 7, "10.00", START);
    assertThat(waiting(Duration.ofMinutes(5))).isEqualTo(tuple(WaitsFor.PAYMENT, false));

    repository.happened(1, Moment.PAID, START);
    assertThat(waiting(Duration.ofMinutes(5))).isEqualTo(tuple(WaitsFor.RESTAURANT, false));
    assertThat(waiting(Duration.ofMinutes(11))).isEqualTo(tuple(WaitsFor.RESTAURANT, true));

    // the restaurant decides itself how long it needs
    repository.accepted(1, START.plus(Duration.ofMinutes(40)), START);
    assertThat(waiting(Duration.ofMinutes(39))).isEqualTo(tuple(WaitsFor.KITCHEN, false));
    assertThat(waiting(Duration.ofMinutes(41))).isEqualTo(tuple(WaitsFor.KITCHEN, true));

    repository.happened(1, Moment.READY, START);
    assertThat(waiting(Duration.ofMinutes(16))).isEqualTo(tuple(WaitsFor.COURIER, true));

    repository.happened(1, Moment.PICKED_UP, START);
    assertThat(waiting(Duration.ofMinutes(16))).isEqualTo(tuple(WaitsFor.DELIVERY, false));

    repository.happened(1, Moment.DELIVERED, START);
    assertThat(repository.open(START)).isEmpty();
  }

  @Test
  void keepsARefusedRefundUntilAPersonHasLooked() {
    order(1, 7, "10.00", START);
    repository.happened(1, Moment.REFUND_REFUSED, START);
    assertThat(mvc.get().uri("/reports/problems").with(admin("amy"))).hasStatusOk().bodyJson().isStrictlyEqualTo("""
        {
          "refusedRefunds": [
            {"orderId": 1, "restaurantName": "Restaurant 7", "total": 10.00, "refusedAt": "2027-01-01T18:00:00Z"}
          ],
          "stuckEvents": []
        }""");

    assertThat(mvc.post().uri("/reports/refused-refunds/1/done").with(admin("amy"))).hasStatus(HttpStatus.NO_CONTENT);

    assertThat(repository.refusedRefunds()).isEmpty();
    assertThat(jdbc.sql("select refund_done_by from reports.orders").query(String.class).single()).isEqualTo("amy");
    assertThat(mvc.post().uri("/reports/refused-refunds/1/done").with(admin("amy"))).hasStatus(HttpStatus.NOT_FOUND);
  }

  @Test
  void showsAnEventThatNobodyCouldHandle() {
    saveEvent(Instant.now().minus(Duration.ofHours(1)));
    saveEvent(Instant.now());

    assertThat(mvc.get().uri("/reports/problems").with(admin("amy"))).hasStatusOk()
        .bodyJson().extractingPath("$.stuckEvents").asArray().hasSize(1);
    var event = repository.eventsOlderThan(Instant.now().minusSeconds(60)).getFirst();
    assertThat(event.event()).isEqualTo("OrderReceived");
    assertThat(event.listener()).isEqualTo("TrackingListener");
    assertThat(event.attempts()).isEqualTo(3);
  }

  @Test
  void isOnlyForTheOffice() {
    for (var path : List.of("/reports/days", "/reports/restaurants", "/reports/couriers", "/reports/open-orders",
        "/reports/problems")) {
      assertThat(mvc.get().uri(path)).as(path).hasStatus(HttpStatus.UNAUTHORIZED);
      assertThat(mvc.get().uri(path).with(consumer("ada"))).as(path).hasStatus(HttpStatus.FORBIDDEN);
      assertThat(mvc.get().uri(path).with(restaurant("rita"))).as(path).hasStatus(HttpStatus.FORBIDDEN);
      assertThat(mvc.get().uri(path).with(admin("amy"))).as(path).hasStatusOk();
    }
    assertThat(mvc.post().uri("/reports/refused-refunds/1/done").with(consumer("ada"))).hasStatus(HttpStatus.FORBIDDEN);
  }

  @Test
  void refusesAQuestionThatMakesNoSense() {
    for (var query : List.of("days=0", "days=91", "zone=Mars", "zone=%2B03:00")) {
      assertThat(mvc.get().uri(URI.create("/reports/days?" + query)).with(admin("amy"))).as(query)
          .hasStatus(HttpStatus.BAD_REQUEST);
    }
    assertThat(mvc.get().uri("/reports/days?days=7&zone=Europe/Istanbul").with(admin("amy"))).hasStatusOk()
        .bodyJson().extractingPath("$.length()").isEqualTo(7);
  }

  @Test
  void drawsTheStatementOfAMonth() throws Exception {
    when(restaurants.isManager(7, "rita")).thenReturn(true);
    when(restaurants.get(7)).thenReturn(new RestaurantDetails(7, "Ocakbaşı Şişçi", null, List.of()));
    // in Istanbul this is already January
    order(1, 7, "10.00", Instant.parse("2026-12-31T22:30:00Z"));
    order(2, 7, "20.50", START);
    order(3, 7, "40.00", START);
    repository.happened(3, Moment.CANCELLED, START);
    order(4, 8, "80.00", START);
    for (var orderId = 1; orderId <= 4; orderId++) {
      repository.happened(orderId, Moment.PAID, START);
    }

    var answer = mvc.get().uri("/reports/restaurants/7/statement?month=2027-01&zone=Europe/Istanbul")
        .with(restaurant("rita")).exchange();

    assertThat(answer).hasStatusOk().hasContentType("application/pdf")
        .hasHeader("Content-Disposition", "attachment; filename=\"statement-7-2027-01.pdf\"");
    var text = new PdfTextExtractor(new PdfReader(answer.getResponse().getContentAsByteArray())).getTextFromPage(1);
    assertThat(text)
        .contains("Ocakbaşı Şişçi", "January 2027", "Jan 1, 01:30", "#1", "Jan 1, 21:00", "#2", "$30.50")
        .doesNotContain("$40.00", "$80.00");
  }

  @Test
  void showsAStatementOnlyToItsRestaurantAndToTheOffice() {
    when(restaurants.isManager(7, "rita")).thenReturn(true);
    when(restaurants.get(7)).thenReturn(new RestaurantDetails(7, "Rita Pasta", null, List.of()));
    var statement = "/reports/restaurants/7/statement?month=2027-01";

    // also a month without an order has a statement
    assertThat(mvc.get().uri(statement).with(restaurant("rita"))).hasStatusOk();
    assertThat(mvc.get().uri(statement).with(admin("amy"))).hasStatusOk();
    assertThat(mvc.get().uri(statement).with(restaurant("rival"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri(statement).with(consumer("rita"))).hasStatus(HttpStatus.FORBIDDEN);
    assertThat(mvc.get().uri("/reports/restaurants/7/statement?month=soon").with(admin("amy")))
        .hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void announcesEachStatementOnce(PublishedEvents published) {
    order(1, 7, "10.00", Instant.parse("2026-12-15T12:00:00Z"));
    repository.happened(1, Moment.PAID, START);
    order(2, 8, "10.00", Instant.parse("2026-12-15T12:00:00Z"));
    repository.happened(2, Moment.PAID, START);
    repository.happened(2, Moment.CANCELLED, START);

    // in the first night an order can still be cancelled. Then it is the turn of November, and that had no orders.
    announcer.announceLastMonth(Instant.parse("2027-01-01T05:00:00Z"));
    assertThat(published.ofType(StatementReady.class)).isEmpty();

    announcer.announceLastMonth(Instant.parse("2027-01-01T12:00:00Z"));
    announcer.announceLastMonth(Instant.parse("2027-01-01T13:00:00Z"));
    assertThat(published.ofType(StatementReady.class))
        .extracting(StatementReady::restaurantId, StatementReady::month)
        .containsExactly(tuple(7L, YearMonth.parse("2026-12")));
  }

  @Test
  void sendsAStatementAgainWhenSomebodyAsks(PublishedEvents published) {
    when(restaurants.isManager(7, "rita")).thenReturn(true);
    when(restaurants.get(7)).thenReturn(new RestaurantDetails(7, "Rita Pasta", null, List.of()));
    var mail = "/reports/restaurants/7/statement/mail?month=2026-12&zone=Europe/Istanbul";

    assertThat(mvc.post().uri(mail).with(restaurant("rival"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(published.ofType(StatementReady.class)).isEmpty();
    assertThat(mvc.post().uri(mail).with(restaurant("rita"))).hasStatus(HttpStatus.ACCEPTED);
    assertThat(mvc.post().uri(mail).with(admin("amy"))).hasStatus(HttpStatus.ACCEPTED);

    assertThat(published.ofType(StatementReady.class)).hasSize(2)
        .extracting(StatementReady::id).doesNotHaveDuplicates();
  }

  private void order(long orderId, long restaurantId, String total, Instant at) {
    repository.received(orderId, restaurantId, "Restaurant " + restaurantId, Money.of(total), at);
  }

  private void delivered(long orderId, long courierId, String name, Duration waited, Duration onTheWay) {
    order(orderId, 7, "10.00", START);
    repository.courierFound(orderId, courierId, name, START);
    repository.happened(orderId, Moment.READY, START);
    repository.happened(orderId, Moment.PICKED_UP, START.plus(waited));
    repository.happened(orderId, Moment.DELIVERED, START.plus(waited).plus(onTheWay));
  }

  private Tuple waiting(Duration later) {
    var order = repository.open(START.plus(later)).getFirst();
    return tuple(order.waitsFor(), order.late());
  }

  private void saveEvent(Instant at) {
    jdbc.sql("""
            insert into events.event_publication
              (id, listener_id, event_type, serialized_event, publication_date, status, completion_attempts)
            values (:id, 'a.b.TrackingListener.on(a.b.OrderReceived)', 'a.b.OrderReceived', '{}', :at, 'FAILED', 3)""")
        .param("id", UUID.randomUUID())
        .param("at", at.atOffset(ZoneOffset.UTC))
        .update();
  }

  private long rows() {
    return jdbc.sql("select count(*) from reports.orders").query(Long.class).single();
  }

  private void publish(Object event) {
    transaction.executeWithoutResult(status -> events.publishEvent(event));
  }

}
