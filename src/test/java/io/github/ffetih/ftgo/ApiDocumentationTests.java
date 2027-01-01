package io.github.ffetih.ftgo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ApiDocumentationTests {

  @Autowired
  private MockMvcTester mvc;

  @Test
  void explainsEveryRequest() throws Exception {
    var withoutText = new ArrayList<String>();
    var paths = description().get("paths");

    paths.properties().forEach(path -> path.getValue().properties().forEach(operation -> {
      if (operation.getValue().path("summary").asString("").isEmpty()) {
        withoutText.add(operation.getKey() + " " + path.getKey());
      }
    }));

    assertThat(paths.size()).isGreaterThan(20);
    assertThat(withoutText).isEmpty();
  }

  @Test
  void takesTheRolesFromTheCode() throws Exception {
    var paths = description().get("paths");

    var accept = paths.get("/orders/{id}/accept").get("post");
    assertThat(accept.get("description").asString()).isEqualTo("For: restaurant.");
    assertThat(accept.get("tags").get(0).asString()).isEqualTo("order");
    assertThat(accept.has("security")).isTrue();
    // one address for two people
    assertThat(paths.get("/orders").get("get").get("description").asString())
        .contains("For: consumer.", "For: restaurant.");
    assertThat(paths.get("/restaurants").get("get").has("security")).isFalse();
    // who has logged in is not a parameter
    assertThat(paths.get("/me").get("get").has("parameters")).isFalse();
  }

  @Test
  void hasAPageThatWorksWithTheLoginOfTheBrowser() {
    assertThat(mvc.get().uri("/swagger-ui.html")).hasStatus3xxRedirection();
    assertThat(mvc.get().uri("/swagger-ui/index.html")).hasStatusOk();
    assertThat(mvc.get().uri("/swagger-ui/swagger-initializer.js")).hasStatus(HttpStatus.OK)
        .bodyText().contains("FTGO_CSRF", "X-XSRF-TOKEN");
  }

  private JsonNode description() throws Exception {
    var answer = mvc.get().uri("/v3/api-docs").exchange();
    assertThat(answer).hasStatusOk();
    return JsonMapper.shared().readTree(answer.getResponse().getContentAsByteArray());
  }

}
