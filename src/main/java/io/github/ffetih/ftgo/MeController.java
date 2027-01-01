package io.github.ffetih.ftgo;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/** A browser never sees its token, so it asks here who has logged in and which pages make sense. */
@RestController
class MeController {

  private static final List<String> ROLES = List.of("consumer", "restaurant", "courier", "admin");

  /** The principal is a token or the user of a session. Both have the same claims. */
  @Operation(summary = "Who has logged in, and with which roles")
  @GetMapping("/me")
  @PreAuthorize("isAuthenticated()")
  Me me(@AuthenticationPrincipal ClaimAccessor user, Authentication login) {
    var name = Objects.requireNonNullElse(user.getClaimAsString("preferred_username"), login.getName());
    // the issuer has more roles, but only these mean something here
    var roles = ROLES.stream()
        .filter(role -> login.getAuthorities().stream().anyMatch(it -> ("ROLE_" + role).equals(it.getAuthority())))
        .toList();
    return new Me(name, roles);
  }

  record Me(String name, List<String> roles) {
  }

}
