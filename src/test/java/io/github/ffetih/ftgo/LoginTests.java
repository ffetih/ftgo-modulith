package io.github.ffetih.ftgo;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** With real tokens. The other tests only say who is logged in. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class LoginTests {

  private static final FakeIdentityProvider ISSUER = FakeIdentityProvider.start(0);

  private static final FakeIdentityProvider STRANGER = FakeIdentityProvider.start(0);

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping endpoints;

  @DynamicPropertySource
  static void useTheFake(DynamicPropertyRegistry registry) {
    registry.add("ftgo.login.issuer", ISSUER::issuer);
  }

  @AfterAll
  static void stop() {
    ISSUER.close();
    STRANGER.close();
  }

  @Test
  void letsInWhoHasAGoodToken() {
    assertThat(createConsumer(ISSUER.token("consumer", "ada"))).hasStatus(HttpStatus.CREATED);
  }

  @Test
  void refusesWhoHasNone() {
    assertThat(mvc.get().uri("/consumers/1")).hasStatus(HttpStatus.UNAUTHORIZED);
    assertThat(mvc.post().uri("/consumers")).hasStatus(HttpStatus.UNAUTHORIZED);
    assertThat(createConsumer("nonsense")).hasStatus(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void refusesATokenThatIsNotForUs() {
    var later = Instant.now().plusSeconds(3600);

    assertThat(createConsumer(STRANGER.token("consumer", "ada"))).as("issuer").hasStatus(HttpStatus.UNAUTHORIZED);
    assertThat(createConsumer(ISSUER.token("consumer", "ada", "another-app", later)))
        .as("client").hasStatus(HttpStatus.UNAUTHORIZED);
    assertThat(createConsumer(ISSUER.token("consumer", "ada", "ftgo-modulith", Instant.now().minusSeconds(120))))
        .as("expired").hasStatus(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void refusesTheWrongRole() {
    assertThat(createConsumer(ISSUER.token("courier", "can"))).hasStatus(HttpStatus.FORBIDDEN);
  }

  @Test
  void saysWhoIsLoggedIn() {
    assertThat(mvc.get().uri("/me").header("Authorization", "Bearer " + ISSUER.token("courier", "can")))
        .hasStatusOk().bodyJson().isStrictlyEqualTo("""
            {"name": "can", "roles": ["courier"]}""");
    assertThat(mvc.get().uri("/me").header("Authorization", "Bearer " + ISSUER.token("admin", "amy")))
        .hasStatusOk().bodyJson().extractingPath("$.roles").asArray().containsExactly("admin");
    assertThat(mvc.get().uri("/me")).hasStatus(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void needsNoLoginForAMenu() {
    assertThat(mvc.get().uri("/restaurants")).hasStatusOk();
    assertThat(mvc.get().uri("/restaurants/mine")).hasStatus(HttpStatus.UNAUTHORIZED);
    assertThat(mvc.get().uri("/restaurants/999999")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
  }

  @Test
  void saysAtEveryEndpointWhoMayUseIt() {
    // a new endpoint without a role makes this red, so nobody can forget it
    assertThat(endpoints.getHandlerMethods().values())
        .filteredOn(method -> method.getBeanType().getPackageName().startsWith("io.github.ffetih.ftgo"))
        .filteredOn(method -> !AnnotatedElementUtils.hasAnnotation(method.getMethod(), PreAuthorize.class))
        .extracting(method -> method.getBeanType().getSimpleName() + "." + method.getMethod().getName())
        .containsExactlyInAnyOrder(
            "RestaurantController.list", "RestaurantController.get", "PaymentController.comeBack",
            "StripeWebhookController.receive", "ReviewController.list", "ReviewController.ratings");
  }

  private MvcTestResult createConsumer(String token) {
    return mvc.post().uri("/consumers")
        .header("Authorization", "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"firstName": "Ada", "lastName": "Yilmaz"}""")
        .exchange();
  }

}
