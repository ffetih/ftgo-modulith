package io.github.ffetih.ftgo;

import io.github.ffetih.ftgo.payment.PaymentReceived;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The same application twice, with one database. A user must not see at which one he is. */
class TwoApplicationsTests {

  private static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:18");

  private static final FakeIdentityProvider ISSUER = FakeIdentityProvider.start(0);

  private static ConfigurableApplicationContext first;

  private static ConfigurableApplicationContext second;

  private final CookieManager cookies = new CookieManager();

  /** Cookies do not care about the port, so for this browser both are the same page. */
  private final HttpClient browser = HttpClient.newBuilder()
      .cookieHandler(cookies).followRedirects(HttpClient.Redirect.NORMAL).build();

  private final HttpClient program = HttpClient.newHttpClient();

  @BeforeAll
  static void startBoth() {
    DATABASE.start();
    first = start();
    second = start();
  }

  @AfterAll
  static void stop() {
    second.close();
    first.close();
    ISSUER.close();
    DATABASE.stop();
  }

  @Test
  void keepsTheLoginAtBoth() throws Exception {
    var loginPage = get(browser, url(first, "/oauth2/authorization/ftgo"));
    get(browser, URI.create(loginPage.uri() + "&user=ada&role=consumer"));

    assertThat(get(browser, url(second, "/me")).body()).isEqualTo("{\"name\":\"ada\",\"roles\":[\"consumer\"]}");

    var logout = HttpRequest.newBuilder(url(second, "/logout"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString("_csrf=" + cookie("FTGO_CSRF")));
    var session = cookie("FTGO_SESSION");
    browser.send(logout.build(), BodyHandlers.ofString());

    // also when somebody has kept the old cookie
    var old = HttpRequest.newBuilder(url(first, "/me")).header("Cookie", "FTGO_SESSION=" + session);
    assertThat(program.send(old.build(), BodyHandlers.ofString()).statusCode()).isEqualTo(401);
  }

  @Test
  void savesNoTokenThatCouldBeUsed() throws Exception {
    var loginPage = get(browser, url(first, "/oauth2/authorization/ftgo"));
    get(browser, URI.create(loginPage.uri() + "&user=eve&role=consumer"));

    // the login itself, and nothing with the access token or our secret
    assertThat(first.getBean(JdbcClient.class).sql("""
            select attribute_name from sessions.spring_session_attributes
            join sessions.spring_session on primary_id = session_primary_id
            where principal_name = 'eve'""").query(String.class).list()).containsExactly("SPRING_SECURITY_CONTEXT");
  }

  @Test
  void showsAtOneWhatHappensAtTheOther() throws Exception {
    var ada = ISSUER.token("consumer", "ada");
    var rita = ISSUER.token("restaurant", "rita");
    post(first, ada, "/consumers", """
        {"firstName": "Ada", "lastName": "Yilmaz"}""");
    var restaurant = location(post(first, rita, "/restaurants", """
        {
          "name": "Ocakbasi",
          "address": {"street1": "Istiklal 1", "city": "Istanbul", "zip": "34430"},
          "menu": [{"id": "1", "name": "Lentil soup", "price": 4.50}]
        }"""));
    var order = location(post(first, ada, "/orders", """
        {
          "restaurantId": %s,
          "deliveryAddress": {"street1": "Bagdat 5", "city": "Istanbul", "zip": "34710"},
          "items": [{"menuItemId": "1", "quantity": 2}],
          "cardToken": "any card"
        }""".formatted(restaurant.replace("/restaurants/", ""))));
    await().untilAsserted(() -> assertThat(get(program, url(second, order), ada).body()).contains("PLACED"));

    var lines = new CopyOnWriteArrayList<String>();
    listen(url(second, order.replace("/orders/", "/tracking/") + "/stream"), ada, lines);
    await().untilAsserted(() -> assertThat(lines).anyMatch(line -> line.contains("PAID")));

    post(first, rita, order + "/accept", "{\"readyBy\": \"" + Instant.now().plusSeconds(1800) + "\"}");

    await().atMost(5, TimeUnit.SECONDS)
        .untilAsserted(() -> assertThat(lines).anyMatch(line -> line.contains("ACCEPTED")));
  }

  @Test
  void endsWhatAStoppedApplicationHasLeft() {
    var jdbc = first.getBean(JdbcClient.class);
    jdbc.sql("""
            insert into events.event_publication (id, listener_id, event_type, serialized_event, publication_date,
              status, completion_attempts)
            values (gen_random_uuid(), :listener, :type, '{"reference": 999999, "at": "2027-01-01T18:00:00Z"}',
              now() - interval '2 minutes', 'PROCESSING', 1)""")
        .param("listener",
            "io.github.ffetih.ftgo.tracking.TrackingListener.on(" + PaymentReceived.class.getName() + ")")
        .param("type", PaymentReceived.class.getName())
        .update();

    await().untilAsserted(() -> {
      second.getBean(EventRetry.class).retry();
      assertThat(jdbc.sql("select step from tracking.steps where order_id = 999999").query(String.class).list())
          .containsExactly("PAID");
    });
  }

  @Test
  void leavesNoLockBehind() {
    first.getBean(EventRetry.class).retry();
    second.getBean(EventRetry.class).retry();

    assertThat(first.getBean(JdbcClient.class)
        .sql("select count(*) from pg_locks where locktype = 'advisory'").query(Long.class).single()).isZero();
  }

  private static ConfigurableApplicationContext start() {
    return new SpringApplicationBuilder(FtgoApplication.class)
        .initializers(context -> context.getBeanFactory().registerSingleton("noTestClasses", new NoTestClasses()))
        .run(
            "--server.port=0",
            "--spring.datasource.url=" + DATABASE.getJdbcUrl(),
            "--spring.datasource.username=" + DATABASE.getUsername(),
            "--spring.datasource.password=" + DATABASE.getPassword(),
            "--management.tracing.export.enabled=false",
            "--ftgo.login.issuer=" + ISSUER.issuer(),
            "--ftgo.login.client-secret=" + FakeIdentityProvider.CLIENT_SECRET);
  }

  private static URI url(ConfigurableApplicationContext application, String path) {
    return URI.create("http://localhost:" + application.getEnvironment().getProperty("local.server.port") + path);
  }

  private HttpResponse<String> get(HttpClient client, URI uri) throws Exception {
    return client.send(HttpRequest.newBuilder(uri).build(), BodyHandlers.ofString());
  }

  private HttpResponse<String> get(HttpClient client, URI uri, String token) throws Exception {
    return client.send(withToken(uri, token).build(), BodyHandlers.ofString());
  }

  private HttpResponse<String> post(ConfigurableApplicationContext application, String token, String path, String body)
      throws Exception {
    var answer = program.send(withToken(url(application, path), token)
        .header("Content-Type", "application/json")
        .POST(BodyPublishers.ofString(body)).build(), BodyHandlers.ofString());
    assertThat(answer.statusCode()).as(path + " " + answer.body()).isBetween(200, 299);
    return answer;
  }

  private CompletableFuture<Void> listen(URI uri, String token, List<String> lines) {
    return program.sendAsync(withToken(uri, token).build(), BodyHandlers.ofLines())
        .thenAccept(answer -> answer.body().forEach(lines::add));
  }

  private static HttpRequest.Builder withToken(URI uri, String token) {
    return HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token);
  }

  private static String location(HttpResponse<String> answer) {
    return URI.create(answer.headers().firstValue("Location").orElseThrow()).getPath();
  }

  private String cookie(String name) {
    return cookies.getCookieStore().getCookies().stream()
        .filter(it -> it.getName().equals(name)).map(HttpCookie::getValue).findFirst().orElseThrow();
  }

  /** As in production: the containers of the other tests are in the same package, and would start here too. */
  private static class NoTestClasses extends TypeExcludeFilter {

    @Override
    public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
      return reader.getAnnotationMetadata().hasAnnotation(TestConfiguration.class.getName());
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof NoTestClasses;
    }

    @Override
    public int hashCode() {
      return NoTestClasses.class.hashCode();
    }

  }

}
