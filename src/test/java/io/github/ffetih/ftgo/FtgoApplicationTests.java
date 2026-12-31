package io.github.ffetih.ftgo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class FtgoApplicationTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private JdbcClient jdbc;

  @Test
  void isHealthy() {
    assertThat(mvc.get().uri("/actuator/health")).hasStatusOk();
  }

  @Test
  void givesEveryModuleItsOwnSchema() {
    assertThat(jdbc.sql("select schema_name from information_schema.schemata").query(String.class).list())
        .contains("consumers", "restaurants", "payments", "orders", "couriers", "tracking");
  }

}
