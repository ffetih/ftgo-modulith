package io.github.ffetih.ftgo;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Makes tokens for everybody who asks, without a password. It has the same addresses and the same tokens as the real
 * one, as far as we use them.
 */
public class FakeIdentityProvider implements AutoCloseable {

  public static final String CLIENT_SECRET = "fake-secret";

  private static final String CLIENT = "ftgo-modulith";

  private static final String OPENID = "/realms/ftgo/protocol/openid-connect";

  /** The same people as in scripts/identity-provider/setup.sh. */
  private static final List<Login> PEOPLE = List.of(new Login("alice", "consumer"), new Login("bob", "consumer"),
      new Login("rita", "restaurant"), new Login("ron", "restaurant"), new Login("carl", "courier"),
      new Login("amy", "admin"));

  private final HttpServer server;

  private final RSAKey key;

  /** Who has logged in and not yet got the tokens. */
  private final Map<String, Code> codes = new ConcurrentHashMap<>();

  private FakeIdentityProvider(HttpServer server, RSAKey key) {
    this.server = server;
    this.key = key;
  }

  /** With port 0 it takes a free one. */
  public static FakeIdentityProvider start(int port) {
    try {
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
      var fake = new FakeIdentityProvider(server, new RSAKeyGenerator(2048).keyID("fake").generate());
      server.createContext("/", exchange -> {
        try (exchange) {
          fake.answer(exchange);
        }
      });
      server.start();
      return fake;
    } catch (IOException | JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private void answer(HttpExchange exchange) throws IOException {
    var path = exchange.getRequestURI().getPath();
    var query = parameters(exchange.getRequestURI().getRawQuery());
    switch (path) {
      case "/realms/ftgo/.well-known/openid-configuration" -> send(exchange, 200, "application/json", """
          {
            "issuer": "%1$s",
            "jwks_uri": "%2$s/certs",
            "authorization_endpoint": "%2$s/auth",
            "token_endpoint": "%2$s/token",
            "end_session_endpoint": "%2$s/logout",
            "response_types_supported": ["code"],
            "subject_types_supported": ["public"],
            "id_token_signing_alg_values_supported": ["RS256"]
          }""".formatted(issuer(), url() + OPENID));
      case OPENID + "/certs" -> send(exchange, 200, "application/json", new JWKSet(key.toPublicJWK()).toString());
      case OPENID + "/auth" -> logIn(exchange, query);
      case OPENID + "/token" -> tokens(exchange);
      case OPENID + "/logout" -> redirect(exchange, query.get("post_logout_redirect_uri"));
      default -> {
        if (path.startsWith("/token/")) {
          send(exchange, 200, "text/plain", token(path.split("/")[2], path.split("/")[3]));
        } else {
          exchange.sendResponseHeaders(404, -1);
        }
      }
    }
  }

  /** Shows who there is. A click is the login: the same address again, with a user and a role. */
  private void logIn(HttpExchange exchange, Map<String, String> query) throws IOException {
    if (!query.containsKey("user")) {
      var here = exchange.getRequestURI().toString().replace("&", "&amp;");
      var links = PEOPLE.stream()
          .map(it -> "<li><a href=\"%s&amp;user=%s&amp;role=%s\">%2$s</a>, %3$s</li>".formatted(here, it.user, it.role))
          .collect(Collectors.joining("\n"));
      send(exchange, 200, "text/html", """
          <!doctype html><html lang="en"><title>Fake login</title>
          <body style="font: 1.1rem/2 system-ui; max-width: 30rem; margin: 3rem auto">
          <h1>Who are you?</h1><p>This is a fake, nobody asks for a password.</p>
          <ul>%s</ul></body></html>""".formatted(links));
      return;
    }
    var code = UUID.randomUUID().toString();
    codes.put(code, new Code(new Login(query.get("user"), query.get("role")), query.get("nonce")));
    redirect(exchange, query.get("redirect_uri") + "?code=" + code + "&state="
        + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8));
  }

  /** A code works once, and only for who knows the secret. */
  private void tokens(HttpExchange exchange) throws IOException {
    var form = parameters(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    if (exchange.getRequestHeaders().containsKey("Upgrade")) {
      // the real one behind its proxy does not understand this question for HTTP/2
      exchange.sendResponseHeaders(400, -1);
      return;
    }
    var secret = "Basic " + Base64.getEncoder()
        .encodeToString((CLIENT + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
    if (!secret.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
      send(exchange, 401, "application/json", "{\"error\": \"invalid_client\"}");
      return;
    }
    var code = codes.remove(form.getOrDefault("code", ""));
    if (code == null) {
      send(exchange, 400, "application/json", "{\"error\": \"invalid_grant\"}");
      return;
    }
    // as with the real one, the roles are only in the access token
    var expiresAt = Instant.now().plusSeconds(300);
    var idToken = sign(claims(code.login.user, CLIENT, expiresAt).audience(CLIENT).claim("nonce", code.nonce));
    send(exchange, 200, "application/json", """
        {"access_token": "%s", "id_token": "%s", "token_type": "Bearer", "expires_in": 300}"""
        .formatted(token(code.login.role, code.login.user, CLIENT, expiresAt), idToken));
  }

  public String issuer() {
    return url() + "/realms/ftgo";
  }

  private String url() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  /** Also over HTTP: /token/{role}/{userId} */
  public String token(String role, String userId) {
    return token(role, userId, CLIENT, Instant.now().plusSeconds(3600));
  }

  String token(String role, String userId, String client, Instant expiresAt) {
    return sign(claims(userId, client, expiresAt).claim("realm_access", Map.of("roles", List.of(role))));
  }

  private JWTClaimsSet.Builder claims(String userId, String client, Instant expiresAt) {
    return new JWTClaimsSet.Builder()
        .issuer(issuer())
        .subject(userId)
        .claim("azp", client)
        .claim("preferred_username", userId)
        .issueTime(Date.from(expiresAt.minusSeconds(3600)))
        .expirationTime(Date.from(expiresAt));
  }

  private String sign(JWTClaimsSet.Builder claims) {
    try {
      var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
          claims.build());
      token.sign(new RSASSASigner(key));
      return token.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void send(HttpExchange exchange, int status, String type, String text) throws IOException {
    var bytes = text.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", type);
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  private static void redirect(HttpExchange exchange, String url) throws IOException {
    exchange.getResponseHeaders().set("Location", url);
    exchange.sendResponseHeaders(302, -1);
  }

  private static Map<String, String> parameters(String text) {
    return text == null || text.isEmpty() ? Map.of() : Arrays.stream(text.split("&"))
        .map(it -> it.split("=", 2))
        .collect(Collectors.toMap(it -> it[0], it -> URLDecoder.decode(it[1], StandardCharsets.UTF_8)));
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private record Login(String user, String role) {
  }

  private record Code(Login login, String nonce) {
  }

}
