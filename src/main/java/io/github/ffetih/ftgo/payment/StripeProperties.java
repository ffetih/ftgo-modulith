package io.github.ffetih.ftgo.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secretKey without it the demo provider is used
 * @param currency the one currency of the application, Stripe wants it in small letters
 */
@ConfigurationProperties("ftgo.stripe")
record StripeProperties(String secretKey, String baseUrl, String currency) {

  boolean isActive() {
    return secretKey != null && !secretKey.isBlank();
  }

  @Override
  public String toString() {
    return "StripeProperties[baseUrl=" + baseUrl + ", currency=" + currency + "]";
  }

}
