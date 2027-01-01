package io.github.ffetih.ftgo;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The page at /swagger-ui.html. What it says about modules and roles comes from the code, so it cannot get old. */
@Configuration(proxyBeanMethods = false)
class ApiDocumentation {

  private static final String TOKEN = "token";

  private static final Pattern ROLE = Pattern.compile("'(\\w+)'");

  @Bean
  OpenAPI api() {
    return new OpenAPI()
        .info(new Info().title("FTGO").version("1").description("""
            Order, pay, cook, deliver.

            Log in at [the page](/) first and come back here: then every request works as this user. \
            A program sends a token instead, see "Authorize"."""))
        .components(new Components().addSecuritySchemes(TOKEN, new SecurityScheme()
            .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
            .description("A token of the identity provider. It is not needed after a login at the page.")));
  }

  @Bean
  OperationCustomizer moduleAndRoles() {
    return (operation, method) -> {
      var module = method.getBeanType().getPackageName().substring(getClass().getPackageName().length());
      operation.setTags(List.of(module.isEmpty() ? "login" : module.substring(1)));

      var rule = method.getMethodAnnotation(PreAuthorize.class);
      if (rule == null) {
        describe(operation, "For everybody, without a login.");
        return operation;
      }
      var roles = ROLE.matcher(rule.value()).results().map(role -> role.group(1)).toList();
      describe(operation, roles.isEmpty() ? "For everybody with a login." : "For: " + String.join(", ", roles) + ".");
      return operation.security(List.of(new SecurityRequirement().addList(TOKEN)));
    };
  }

  /** Two methods can share an address, for example GET /orders. Then both say for whom they are. */
  private static void describe(Operation operation, String text) {
    var lines = new ArrayList<String>();
    if (operation.getDescription() != null) {
      lines.add(operation.getDescription());
    }
    if (!lines.contains(text)) {
      lines.add(text);
    }
    operation.setDescription(String.join("\n\n", lines));
  }

}
