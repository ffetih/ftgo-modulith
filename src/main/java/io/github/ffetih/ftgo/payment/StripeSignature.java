package io.github.ffetih.ftgo.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;

/**
 * Checks that a webhook is from Stripe, as in
 * <a href="https://docs.stripe.com/webhooks?verify=verify-manually">their documentation</a>.
 */
final class StripeSignature {

  /** An older message can be a copy that somebody sends again. */
  private static final Duration TOLERANCE = Duration.ofMinutes(5);

  private StripeSignature() {
  }

  static boolean isValid(byte[] body, String header, String secret, Instant now) {
    if (header == null || secret == null || secret.isBlank()) {
      return false;
    }
    String time = null;
    var signatures = new ArrayList<String>();
    for (var entry : header.split(",")) {
      var parts = entry.strip().split("=", 2);
      if (parts.length == 2 && parts[0].equals("t")) {
        time = parts[1];
      } else if (parts.length == 2 && parts[0].equals("v1")) {
        signatures.add(parts[1]);
      }
    }
    if (time == null || !time.matches("\\d{1,12}")) {
      return false;
    }
    var expected = sign(time, body, secret).getBytes(StandardCharsets.UTF_8);
    // isEqual always takes the same time, so nobody can guess the signature piece by piece
    var matches = signatures.stream()
        .anyMatch(signature -> MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.UTF_8)));
    var age = Duration.between(Instant.ofEpochSecond(Long.parseLong(time)), now).abs();
    return matches && age.compareTo(TOLERANCE) <= 0;
  }

  static String sign(String time, byte[] body, String secret) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      mac.update((time + ".").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(mac.doFinal(body));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

}
