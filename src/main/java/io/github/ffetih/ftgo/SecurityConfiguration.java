package io.github.ffetih.ftgo;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.SupplierClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.WebUtils;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Who are you? The token answers this here. Which role may do what stands next to every endpoint, and what belongs to
 * whom is known only in the modules.
 *
 * <p>There are two ways in. A program sends its token with every request. A browser has only a cookie: the login
 * happens here, on the server, and the token never leaves it. After that, the rules are the same for both.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(LoginProperties.class)
class SecurityConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(SecurityConfiguration.class);

  private static final String CLIENT = "ftgo";

  private static final String START_LOGIN = "/oauth2/authorization/" + CLIENT;

  /** What a browser may open before it has our cookie. */
  private static final RequestMatcher PAGES = new OrRequestMatcher(
      path("/"), path("/index.html"), path("/favicon.svg"), path("/assets/**"),
      path("/oauth2/**"), path("/login/**"), path("/logout"), path("/swagger-ui.html"), path("/swagger-ui/**"),
      path("/v3/api-docs/**"));

  @Bean
  @Order(1)
  SecurityFilterChain browser(HttpSecurity http, ClientRegistrationRepository clients, JwtDecoder tokens,
      @Value("${server.servlet.session.cookie.name}") String cookie) throws Exception {
    var logout = new OidcClientInitiatedLogoutSuccessHandler(clients);
    logout.setPostLogoutRedirectUri("{baseUrl}/");
    return http
        // another page cannot add this header, so a request with it is never one that a cookie has to protect
        .securityMatcher(request -> request.getHeader(HttpHeaders.AUTHORIZATION) == null
            && (WebUtils.getCookie(request, cookie) != null || PAGES.matches(request)))
        // the browser sends the cookie also when another page asks for it, so a change needs a second proof
        .csrf(csrf -> csrf.csrfTokenRepository(csrfCookie()).csrfTokenRequestHandler(csrfAlways()))
        .authorizeHttpRequests(requests -> {
          requests.requestMatchers(HttpMethod.GET, "/", "/index.html", "/favicon.svg", "/assets/**",
              "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
          rules(requests);
        })
        .oauth2Login(login -> login
            .loginPage(START_LOGIN)
            .authorizedClientRepository(new NoTokens())
            .tokenEndpoint(token -> token.accessTokenResponseClient(tokenClient()))
            .userInfoEndpoint(user -> user.oidcUserService(request -> user(request, tokens)))
            // not back to the login page, or a wrong secret sends the browser around in a circle
            .failureHandler((request, response, failure) -> {
              LOG.warn("Login failed: {}", failure.getMessage());
              response.sendRedirect(request.getContextPath() + "/?login=failed");
            }))
        .logout(out -> out.logoutSuccessHandler(logout))
        // the page knows itself what was open, and starts the login with a link. A script gets a 401.
        .requestCache(cache -> cache.disable())
        .exceptionHandling(errors -> errors.authenticationEntryPoint(new BearerTokenAuthenticationEntryPoint()))
        .build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain programs(HttpSecurity http) throws Exception {
    return http
        // there is no cookie, so no other page can use the login of somebody
        .csrf(csrf -> csrf.disable())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(SecurityConfiguration::rules)
        .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.jwtAuthenticationConverter(authentication())))
        .build();
  }

  private static void rules(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry requests) {
    requests
        // the end of a stream and the page of an error belong to a request that was already checked
        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
        .requestMatchers(HttpMethod.GET, "/actuator/health/**", "/restaurants", "/restaurants/*", "/reviews",
            "/reviews/ratings", "/payments/return")
        .permitAll()
        // Stripe has no login, it signs its messages
        .requestMatchers(HttpMethod.POST, "/payments/webhooks/stripe").permitAll()
        .anyRequest().authenticated();
  }

  /** Asks the issuer for its addresses with the first login, so the application also starts without it. */
  @Bean
  ClientRegistrationRepository clientRegistrations(LoginProperties login) {
    return new SupplierClientRegistrationRepository(() -> new InMemoryClientRegistrationRepository(
        ClientRegistrations.fromIssuerLocation(login.issuer())
            .registrationId(CLIENT)
            .clientId(login.clientId())
            .clientSecret(login.clientSecret())
            .scope("openid")
            .build()));
  }

  /**
   * As the one of Spring, with two differences. It does not wait for ever. And it does not ask for HTTP/2: with plain
   * HTTP, a proxy can pass only half of this question on, and then the answer never comes.
   */
  private static RestClientAuthorizationCodeTokenResponseClient tokenClient() {
    var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(2))
        .build());
    requests.setReadTimeout(Duration.ofSeconds(10));
    var client = new RestClientAuthorizationCodeTokenResponseClient();
    client.setRestClient(RestClient.builder()
        .requestFactory(requests)
        .configureMessageConverters(converters -> converters
            .addCustomConverter(new FormHttpMessageConverter())
            .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
        .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
        .build());
    return client;
  }

  /** The roles are only in the access token. So we check it as if a program had sent it, and keep the same roles. */
  private static OidcUser user(OidcUserRequest request, JwtDecoder tokens) {
    try {
      return new DefaultOidcUser(roles(tokens.decode(request.getAccessToken().getTokenValue())), request.getIdToken());
    } catch (JwtException e) {
      throw new OAuth2AuthenticationException(new OAuth2Error("invalid_token"), e.getMessage(), e);
    }
  }

  private static CookieCsrfTokenRepository csrfCookie() {
    // our own page has to read it, that is the proof
    var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
    repository.setCookieName("FTGO_CSRF");
    return repository;
  }

  private static CsrfTokenRequestAttributeHandler csrfAlways() {
    var handler = new CsrfTokenRequestAttributeHandler();
    // without a name it makes the cookie with every answer, and not only when somebody asks for the token
    handler.setCsrfRequestAttributeName(null);
    return handler;
  }

  private static RequestMatcher path(String pattern) {
    return PathPatternRequestMatcher.withDefaults().matcher(pattern);
  }

  /** Asks the issuer for its keys with the first token, so the application also starts without it. */
  @Bean
  JwtDecoder jwtDecoder(LoginProperties login) {
    return new SupplierJwtDecoder(() -> {
      var decoder = NimbusJwtDecoder.withIssuerLocation(login.issuer()).build();
      decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
          JwtValidators.createDefaultWithIssuer(login.issuer()),
          new JwtClaimValidator<String>("azp", client -> client != null && login.clients().contains(client))));
      return decoder;
    });
  }

  private static JwtAuthenticationConverter authentication() {
    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(SecurityConfiguration::roles);
    return converter;
  }

  /** The only place that knows where the identity provider writes the roles. */
  private static Collection<GrantedAuthority> roles(Jwt token) {
    if (token.getClaim("realm_access") instanceof Map<?, ?> access && access.get("roles") instanceof List<?> roles) {
      return roles.stream()
          .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
          .toList();
    }
    return List.of();
  }

  /**
   * After the login nobody here needs the access token any more. So we forget it, or it would be in the session, and
   * with it in the database, together with our secret.
   */
  private static class NoTokens implements OAuth2AuthorizedClientRepository {

    @Override
    public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String client, Authentication user,
        HttpServletRequest request) {
      return null;
    }

    @Override
    public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication user, HttpServletRequest request,
        HttpServletResponse response) {
      // on purpose
    }

    @Override
    public void removeAuthorizedClient(String client, Authentication user, HttpServletRequest request,
        HttpServletResponse response) {
      // there is none
    }

  }

}
