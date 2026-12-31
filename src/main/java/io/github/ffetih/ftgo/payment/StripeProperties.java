package io.github.ffetih.ftgo.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secretKey without it the demo provider is used
 * @param webhookSecret with this we know that a webhook is really from Stripe
 * @param returnUrl where the bank sends the consumer after 3-D Secure
 * @param currency the one currency of the application, Stripe wants it in small letters
 */
@ConfigurationProperties("ftgo.stripe")
record StripeProperties(
    String secretKey,
    String webhookSecret,
    String baseUrl,
    String returnUrl,
    String currency) {

  boolean isActive() {
    return secretKey != null && !secretKey.isBlank();
  }

  @Override
  public String toString() {
    return "StripeProperties[baseUrl=" + baseUrl + ", returnUrl=" + returnUrl + ", currency=" + currency + "]";
  }

}
