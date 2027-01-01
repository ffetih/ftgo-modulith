package io.github.ffetih.ftgo;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import static org.assertj.core.api.Assertions.assertThat;

class ModularityTests {

  private final ApplicationModules modules = ApplicationModules.of(FtgoApplication.class);

  @Test
  void findsAllModules() {
    // without this, the next test would also be green when it finds nothing to check
    assertThat(modules.stream().map(module -> module.getIdentifier().toString()))
        .containsExactlyInAnyOrder("consumer", "restaurant", "payment", "order", "courier", "tracking", "review",
            "report", "notification", "shared");
  }

  @Test
  void keepsTheBoundaries() {
    modules.verify();
  }

  @Test
  void drawsTheModules() {
    // the result is in target/spring-modulith-docs
    new Documenter(modules).writeDocumentation();
  }

}
