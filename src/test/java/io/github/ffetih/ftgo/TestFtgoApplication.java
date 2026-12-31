package io.github.ffetih.ftgo;

import io.github.ffetih.ftgo.payment.FakeStripe;
import org.springframework.boot.SpringApplication;

/**
 * Starts the application with its own PostgreSQL, a fake of Stripe and a fake identity provider:
 * mvn spring-boot:test-run
 *
 * <p>With FTGO_ISSUER in the environment it uses that identity provider and not the fake.
 */
public class TestFtgoApplication {

  public static void main(String[] args) {
    var stripe = FakeStripe.start();
    stripe.sendWebhooksTo("http://localhost:8094/payments/webhooks/stripe");
    var issuer = System.getenv("FTGO_ISSUER");
    if (issuer == null) {
      issuer = FakeIdentityProvider.start(8095).issuer();
    }
    SpringApplication.from(FtgoApplication::main)
        .with(TestDatabase.class)
        .run(
            "--ftgo.login.issuer=" + issuer,
            "--ftgo.stripe.secret-key=sk_test_fake",
            "--ftgo.stripe.webhook-secret=" + FakeStripe.WEBHOOK_SECRET,
            "--ftgo.stripe.base-url=" + stripe.url());
  }

}
