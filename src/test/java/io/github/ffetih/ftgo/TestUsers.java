package io.github.ffetih.ftgo;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/** Somebody who is already logged in. LoginTests shows that this is only possible with a good token. */
public final class TestUsers {

  private TestUsers() {
  }

  public static RequestPostProcessor consumer(String userId) {
    return user(userId, "consumer");
  }

  public static RequestPostProcessor restaurant(String userId) {
    return user(userId, "restaurant");
  }

  public static RequestPostProcessor courier(String userId) {
    return user(userId, "courier");
  }

  public static RequestPostProcessor admin(String userId) {
    return user(userId, "admin");
  }

  private static RequestPostProcessor user(String userId, String role) {
    return jwt().jwt(token -> token.subject(userId)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

}
