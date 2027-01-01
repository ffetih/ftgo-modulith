package io.github.ffetih.ftgo;

import io.github.ffetih.ftgo.payment.FakeStripe;
import org.springframework.boot.SpringApplication;

/**
 * Starts the application with its own PostgreSQL, a fake of Stripe, a fake identity provider, a mailbox
 * and Jaeger:
 * mvn spring-boot:test-run
 *
 * <p>With FTGO_ISSUER in the environment it uses that identity provider and not the fake.
 */
public class TestFtgoApplication {

  public static void main(String[] args) {
    var stripe = FakeStripe.start();
    stripe.sendWebhooksTo("http://localhost:8094/payments/webhooks/stripe");
    if (System.getenv("FTGO_ISSUER") == null) {
      System.setProperty("ftgo.login.issuer", FakeIdentityProvider.start(8095).issuer());
      System.setProperty("ftgo.login.client-secret", FakeIdentityProvider.CLIENT_SECRET);
    }
    SpringApplication.from(FtgoApplication::main)
        .with(TestDatabase.class, TestMailbox.class, TestTraces.class)
        .run(
            "--test.mailbox.port=8096",
            "--ftgo.stripe.secret-key=sk_test_fake",
            "--ftgo.stripe.webhook-secret=" + FakeStripe.WEBHOOK_SECRET,
            "--ftgo.stripe.base-url=" + stripe.url());
  }

}
