package io.github.ffetih.ftgo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.util.List;

/** A real mail server that sends nothing. It shows what it got, and can also behave badly when a test wants it. */
@TestConfiguration(proxyBeanMethods = false)
public class TestMailbox {

  private static final int SMTP = 1025;

  private static final int PAGE = 8025;

  @Bean
  GenericContainer<?> mailbox(@Value("${test.mailbox.port:0}") int port) {
    var container = new GenericContainer<>("axllent/mailpit:v1.35")
        .withEnv("MP_ENABLE_CHAOS", "true")
        .withExposedPorts(SMTP, PAGE)
        .waitingFor(Wait.forHttp("/readyz").forPort(PAGE));
    if (port > 0) {
      // for a person, who wants the same address every time
      container.setPortBindings(List.of(port + ":" + PAGE));
    }
    return container;
  }

  @Bean
  DynamicPropertyRegistrar mailServer(GenericContainer<?> mailbox) {
    return properties -> {
      properties.add("spring.mail.host", mailbox::getHost);
      properties.add("spring.mail.port", () -> mailbox.getMappedPort(SMTP));
      properties.add("test.mailbox.url", () -> "http://" + mailbox.getHost() + ":" + mailbox.getMappedPort(PAGE));
    };
  }

}
