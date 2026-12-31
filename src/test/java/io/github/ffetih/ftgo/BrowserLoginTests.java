package io.github.ffetih.ftgo;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import static org.assertj.core.api.Assertions.assertThat;

/** A browser: it keeps cookies and follows redirects, and never sees a token. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestDatabase.class)
class BrowserLoginTests {

  private static final FakeIdentityProvider ISSUER = FakeIdentityProvider.start(0);

  private static final String ADA = """
      {"firstName": "Ada", "lastName": "Yilmaz"}""";

  @LocalServerPort
  private int port;

  @DynamicPropertySource
  static void useTheFake(DynamicPropertyRegistry registry) {
    registry.add("ftgo.login.issuer", ISSUER::issuer);
    registry.add("ftgo.login.client-secret", () -> FakeIdentityProvider.CLIENT_SECRET);
  }

  @AfterAll
  static void stop() {
    ISSUER.close();
  }

  @Test
  void comesBackToThePageAfterTheLogin() throws Exception {
    var browser = new Browser();

    var loginPage = browser.get("/track.html?order=7");
    assertThat(loginPage.uri().toString()).startsWith(ISSUER.issuer());

    var page = browser.choose(loginPage, "ada", "consumer");
    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(page.uri()).isEqualTo(url("/track.html?order=7"));
    assertThat(browser.cookies.getCookieStore().getCookies()).extracting(HttpCookie::getName)
        .containsExactlyInAnyOrder("FTGO_SESSION", "FTGO_CSRF");
    assertThat(browser.cookie("FTGO_SESSION").isHttpOnly()).isTrue();
  }

  @Test
  void isTheSameUserAsWithAToken() throws Exception {
    var created = new Browser().send(json("/consumers", ADA)
        .header("Authorization", "Bearer " + ISSUER.token("consumer", "ada-1")));
    assertThat(created.statusCode()).isEqualTo(201);
    var consumer = URI.create(created.headers().firstValue("Location").orElseThrow()).getPath();

    assertThat(loggedIn("ada-1", "consumer").get(consumer).statusCode()).isEqualTo(200);
    assertThat(loggedIn("bob-1", "consumer").get(consumer).statusCode()).isEqualTo(404);
  }

  @Test
  void hasTheRolesOfTheToken() throws Exception {
    assertThat(loggedIn("ada-2", "consumer").get("/tracking/999999").statusCode()).isEqualTo(404);
    assertThat(loggedIn("can-2", "courier").get("/tracking/999999").statusCode()).isEqualTo(403);
  }

  @Test
  void tellsThePageWhoHasLoggedIn() throws Exception {
    assertThat(loggedIn("rita-1", "restaurant").get("/me").body())
        .isEqualTo("{\"name\":\"rita-1\",\"roles\":[\"restaurant\"]}");
    assertThat(new Browser().get("/me").statusCode()).isEqualTo(401);
  }

  @Test
  void needsNoLoginForThePartsOfThePage() throws Exception {
    assertThat(new Browser().get("/").statusCode()).isEqualTo(200);
    assertThat(new Browser().get("/assets/unknown.js").statusCode()).isEqualTo(404);
  }

  @Test
  void changesNothingForAnotherPage() throws Exception {
    var browser = loggedIn("ada-3", "consumer");

    // another page can make the browser send its cookies, but it cannot read them
    assertThat(browser.send(json("/consumers", ADA)).statusCode()).isEqualTo(403);
    assertThat(browser.send(json("/consumers", ADA)
        .header("X-XSRF-TOKEN", browser.cookie("FTGO_CSRF").getValue())).statusCode()).isEqualTo(201);
  }

  @Test
  void givesAScriptNoLoginPage() throws Exception {
    var answer = new Browser().get("/tracking/1");

    assertThat(answer.statusCode()).isEqualTo(401);
    assertThat(answer.uri()).isEqualTo(url("/tracking/1"));
  }

  @Test
  void refusesALoginThatItDidNotStart() throws Exception {
    var browser = new Browser();

    assertThat(browser.get("/login/oauth2/code/ftgo?code=stolen&state=x").uri()).isEqualTo(url("/?login=failed"));
    assertThat(browser.get("/tracking/1").statusCode()).isEqualTo(401);
  }

  @Test
  void logsOutHereAndAtTheIssuer() throws Exception {
    var browser = loggedIn("ada-4", "consumer");

    var logout = browser.sendWithoutFollowing(HttpRequest.newBuilder(url("/logout"))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(BodyPublishers.ofString("_csrf=" + browser.cookie("FTGO_CSRF").getValue())));

    assertThat(logout.headers().firstValue("Location").orElseThrow())
        .startsWith(ISSUER.issuer()).contains("/logout?id_token_hint=");
    assertThat(browser.get(logout.headers().firstValue("Location").orElseThrow()).uri()).isEqualTo(url("/"));
    assertThat(browser.get("/tracking/1").statusCode()).isEqualTo(401);
    assertThat(browser.get("/track.html?order=1").uri().toString()).startsWith(ISSUER.issuer());
  }

  private Browser loggedIn(String user, String role) throws Exception {
    var browser = new Browser();
    var page = browser.choose(browser.get("/track.html"), user, role);
    assertThat(page.uri()).isEqualTo(url("/track.html"));
    return browser;
  }

  private HttpRequest.Builder json(String path, String body) {
    return HttpRequest.newBuilder(url(path))
        .header("Content-Type", "application/json")
        .POST(BodyPublishers.ofString(body));
  }

  private URI url(String path) {
    return URI.create("http://localhost:" + port).resolve(path);
  }

  private class Browser {

    private final CookieManager cookies = new CookieManager();

    private final HttpClient http = HttpClient.newBuilder()
        .cookieHandler(cookies).followRedirects(HttpClient.Redirect.NORMAL).build();

    HttpResponse<String> get(String path) throws Exception {
      return send(HttpRequest.newBuilder(url(path)));
    }

    /** A click on a name on the page of the fake. */
    HttpResponse<String> choose(HttpResponse<String> loginPage, String user, String role) throws Exception {
      return get(loginPage.uri() + "&user=" + user + "&role=" + role);
    }

    HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
      return http.send(request.build(), BodyHandlers.ofString());
    }

    HttpResponse<String> sendWithoutFollowing(HttpRequest.Builder request) throws Exception {
      return HttpClient.newBuilder().cookieHandler(cookies).build().send(request.build(), BodyHandlers.ofString());
    }

    HttpCookie cookie(String name) {
      return cookies.getCookieStore().getCookies().stream()
          .filter(it -> it.getName().equals(name)).findFirst().orElseThrow();
    }

  }

}
