package io.github.ffetih.ftgo.payment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StripeSignatureTests {

  private static final String SECRET = "whsec_test";

  private static final Instant NOW = Instant.ofEpochSecond(1_798_765_432);

  private static final byte[] BODY = "{\"id\": \"evt_1\"}".getBytes(StandardCharsets.UTF_8);

  /** Made with: printf '1798765432.{"id": "evt_1"}' | openssl dgst -sha256 -hmac whsec_test */
  private static final String SIGNATURE = "d28178b03f6dcb0e8398425103c52544e6e2f543878d7e76188304e37e964e8b";

  private static final String HEADER = "t=1798765432,v1=" + SIGNATURE;

  @Test
  void acceptsWhatStripeHasSigned() {
    assertThat(StripeSignature.isValid(BODY, HEADER, SECRET, NOW)).isTrue();
  }

  @Test
  void acceptsOneOfManySignatures() {
    // while a secret is replaced there are two, and Stripe can add other entries
    var header = "t=1798765432,v1=" + "0".repeat(64) + ",v1=" + SIGNATURE + ",v0=abc,destination=we_1";

    assertThat(StripeSignature.isValid(BODY, header, SECRET, NOW)).isTrue();
  }

  @Test
  void refusesAnotherBodyOrSecret() {
    var otherBody = "{\"id\": \"evt_2\"}".getBytes(StandardCharsets.UTF_8);

    assertThat(StripeSignature.isValid(otherBody, HEADER, SECRET, NOW)).isFalse();
    assertThat(StripeSignature.isValid(BODY, HEADER, "whsec_other", NOW)).isFalse();
    assertThat(StripeSignature.isValid(BODY, HEADER, "", NOW)).isFalse();
  }

  @Test
  void refusesAnOldMessage() {
    assertThat(StripeSignature.isValid(BODY, HEADER, SECRET, NOW.plusSeconds(300))).isTrue();
    assertThat(StripeSignature.isValid(BODY, HEADER, SECRET, NOW.plusSeconds(301))).isFalse();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "nonsense", "t=1798765432", "v1=abc", "t=soon,v1=abc", "t=1798765432,v0=" + SIGNATURE})
  void refusesAHeaderWithoutASignature(String header) {
    assertThat(StripeSignature.isValid(BODY, header, SECRET, NOW)).isFalse();
  }

}
