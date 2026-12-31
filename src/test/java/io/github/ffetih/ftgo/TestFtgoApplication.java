package io.github.ffetih.ftgo;

import io.github.ffetih.ftgo.payment.FakeStripe;
import org.springframework.boot.SpringApplication;

/** Starts the application with its own PostgreSQL and with a fake of Stripe: mvn spring-boot:test-run */
public class TestFtgoApplication {

  public static void main(String[] args) {
    var stripe = FakeStripe.start();
    SpringApplication.from(FtgoApplication::main)
        .with(TestDatabase.class)
        .run("--ftgo.stripe.secret-key=sk_test_fake", "--ftgo.stripe.base-url=" + stripe.url());
  }

}
