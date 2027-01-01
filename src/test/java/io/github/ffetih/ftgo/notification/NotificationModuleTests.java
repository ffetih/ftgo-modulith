package io.github.ffetih.ftgo.notification;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.TestMailbox;
import io.github.ffetih.ftgo.notification.StatementMail.State;
import io.github.ffetih.ftgo.report.StatementReady;
import io.github.ffetih.ftgo.report.Statements;
import io.github.ffetih.ftgo.restaurant.ContactCode;
import io.github.ffetih.ftgo.restaurant.ContactConfirmationNeeded;
import io.github.ffetih.ftgo.restaurant.RestaurantDetails;
import io.github.ffetih.ftgo.restaurant.Restaurants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static io.github.ffetih.ftgo.TestUsers.admin;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/** Starts only this module, and sends to a real mail server. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import({TestDatabase.class, TestMailbox.class})
class NotificationModuleTests {

  private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

  private final HttpClient http = HttpClient.newHttpClient();

  @MockitoBean
  private Statements statements;

  @MockitoBean
  private Restaurants restaurants;

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private StatementMailRepository repository;

  @Autowired
  private FailedEventPublications failedEvents;

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private TransactionTemplate transaction;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private Environment environment;

  @BeforeEach
  void startWithNothing() throws Exception {
    jdbc.sql("truncate notifications.statement_mails, events.event_publication").update();
    mailbox("DELETE", "/messages", "");
    mailbox("PUT", "/chaos", "{}");
    when(restaurants.get(7)).thenReturn(new RestaurantDetails(7, "Ocakbaşı", null, List.of()));
    when(restaurants.contactOf(7)).thenReturn(Optional.of("rita@example.com"));
    when(statements.pdf(7, DECEMBER, ZoneId.of("Europe/Istanbul")))
        .thenReturn("the file".getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void sendsTheStatement() throws Exception {
    var id = ready();

    waitForState(id, State.SENT);
    var mail = mailbox("GET", "/message/latest", "");
    assertThat(mail.at("/To/0/Address").asString()).isEqualTo("rita@example.com");
    assertThat(mail.at("/Subject").asString()).isEqualTo("Your statement for December 2026");
    assertThat(mail.at("/Text").asString()).contains("Ocakbaşı");
    assertThat(mail.at("/Attachments/0/FileName").asString()).isEqualTo("statement-7-2026-12.pdf");
    assertThat(mail.at("/Attachments/0/ContentType").asString()).isEqualTo("application/pdf");
    assertThat(mail.at("/Attachments/0/Size").asInt()).isEqualTo("the file".length());
    assertThat(mail.at("/MessageID").asString()).isEqualTo(id + "@ftgo");
  }

  @Test
  void sendsItOnlyOnceWhenTheEventComesTwice() throws Exception {
    var id = ready();
    waitForState(id, State.SENT);

    publish(new StatementReady(id, 7, DECEMBER, "Europe/Istanbul"));
    publish(new SendRequested(id));

    await().untilAsserted(() -> assertThat(openEvents()).isZero());
    assertThat(mailbox("GET", "/messages", "").at("/total").asInt()).isEqualTo(1);
  }

  @Test
  void triesAgainWhenTheServerHasNoTime() throws Exception {
    mailbox("PUT", "/chaos", """
        {"Recipient": {"ErrorCode": 451, "Probability": 100}}""");
    var id = ready();
    await().untilAsserted(() -> assertThat(jdbc.sql("select status from events.event_publication")
        .query(String.class).list()).containsExactly("FAILED"));
    assertThat(repository.get(id).state()).isEqualTo(State.WAITING);

    mailbox("PUT", "/chaos", "{}");
    failedEvents.resubmit(ResubmissionOptions.defaults());

    waitForState(id, State.SENT);
  }

  @Test
  void stopsWhenTheAddressIsWrong() throws Exception {
    mailbox("PUT", "/chaos", """
        {"Recipient": {"ErrorCode": 550, "Probability": 100}}""");

    var id = ready();

    waitForState(id, State.REFUSED);
    await().untilAsserted(() -> assertThat(openEvents()).isZero());
    assertThat(repository.get(id).problem()).isNotBlank();
  }

  @Test
  void remembersWhoHasNoAddress() throws Exception {
    when(restaurants.contactOf(7)).thenReturn(Optional.empty());

    var id = ready();

    await().untilAsserted(() -> assertThat(repository.newest()).hasSize(1));
    assertThat(repository.get(id).state()).isEqualTo(State.NO_ADDRESS);
    await().untilAsserted(() -> assertThat(openEvents()).isZero());
    assertThat(mailbox("GET", "/messages", "").at("/total").asInt()).isZero();
  }

  @Test
  void sendsTheCodeForANewAddress() throws Exception {
    var codeId = UUID.randomUUID();
    when(restaurants.contactCode(7, codeId)).thenReturn(Optional.of(new ContactCode("new@example.com", "00420042")));

    publish(new ContactConfirmationNeeded(codeId, 7));

    await().untilAsserted(() -> assertThat(openEvents()).isZero());
    var mail = mailbox("GET", "/message/latest", "");
    assertThat(mail.at("/To/0/Address").asString()).isEqualTo("new@example.com");
    assertThat(mail.at("/Text").asString()).contains("00420042");
  }

  @Test
  void sendsNoCodeThatNobodyNeedsAnyMore() throws Exception {
    when(restaurants.contactCode(anyLong(), any())).thenReturn(Optional.empty());

    publish(new ContactConfirmationNeeded(UUID.randomUUID(), 7));

    await().untilAsserted(() -> assertThat(openEvents()).isZero());
    assertThat(mailbox("GET", "/messages", "").at("/total").asInt()).isZero();
  }

  @Test
  void showsTheMailsOnlyToTheOffice() {
    waitForState(ready(), State.SENT);

    assertThat(mvc.get().uri("/notifications/statement-mails").with(admin("amy"))).hasStatusOk().bodyJson()
        .isLenientlyEqualTo("""
            [{"restaurantId": 7, "month": "2026-12", "recipient": "rita@example.com", "state": "SENT"}]""");
    assertThat(mvc.get().uri("/notifications/statement-mails").with(restaurant("rita")))
        .hasStatus(HttpStatus.FORBIDDEN);
  }

  private UUID ready() {
    var id = UUID.randomUUID();
    publish(new StatementReady(id, 7, DECEMBER, "Europe/Istanbul"));
    return id;
  }

  private void publish(Object event) {
    transaction.executeWithoutResult(status -> events.publishEvent(event));
  }

  private void waitForState(UUID id, State state) {
    await().untilAsserted(() -> assertThat(repository.newest()).filteredOn(mail -> mail.id().equals(id))
        .extracting(StatementMail::state).containsExactly(state));
  }

  private long openEvents() {
    return jdbc.sql("select count(*) from events.event_publication").query(Long.class).single();
  }

  private JsonNode mailbox(String method, String path, String body) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(environment.getProperty("test.mailbox.url") + "/api/v1" + path))
        .method(method, BodyPublishers.ofString(body))
        .build();
    var answer = http.send(request, BodyHandlers.ofString());
    assertThat(answer.statusCode()).as("%s %s", method, path).isEqualTo(200);
    return answer.body().startsWith("{") ? JsonMapper.shared().readTree(answer.body()) : null;
  }

}
