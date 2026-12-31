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
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Makes tokens for everybody who asks, without a password. It has the same addresses and the same tokens as the real
 * one, as far as we use them.
 */
public class FakeIdentityProvider implements AutoCloseable {

  private final HttpServer server;

  private final RSAKey key;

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
        var path = exchange.getRequestURI().getPath();
        var answer = switch (path) {
          case "/realms/ftgo/.well-known/openid-configuration" ->
              "{\"issuer\": \"%1$s\", \"jwks_uri\": \"%1$s/protocol/openid-connect/certs\"}".formatted(fake.issuer());
          case "/realms/ftgo/protocol/openid-connect/certs" -> new JWKSet(fake.key.toPublicJWK()).toString();
          default -> path.startsWith("/token/") ? fake.token(path.split("/")[2], path.split("/")[3]) : null;
        };
        if (answer == null) {
          exchange.sendResponseHeaders(404, -1);
        } else {
          var bytes = answer.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", answer.startsWith("{") ? "application/json" : "text/plain");
          exchange.sendResponseHeaders(200, bytes.length);
          exchange.getResponseBody().write(bytes);
        }
        exchange.close();
      });
      server.start();
      return fake;
    } catch (IOException | JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  public String issuer() {
    return "http://localhost:" + server.getAddress().getPort() + "/realms/ftgo";
  }

  /** Also over HTTP: /token/{role}/{userId} */
  public String token(String role, String userId) {
    return token(role, userId, "ftgo-modulith", Instant.now().plusSeconds(3600));
  }

  String token(String role, String userId, String client, Instant expiresAt) {
    try {
      var claims = new JWTClaimsSet.Builder()
          .issuer(issuer())
          .subject(userId)
          .claim("azp", client)
          .claim("realm_access", Map.of("roles", List.of(role)))
          .issueTime(Date.from(expiresAt.minusSeconds(3600)))
          .expirationTime(Date.from(expiresAt))
          .build();
      var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      token.sign(new RSASSASigner(key));
      return token.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }

}
