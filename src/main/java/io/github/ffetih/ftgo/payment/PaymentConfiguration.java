package io.github.ffetih.ftgo.payment;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(StripeProperties.class)
class PaymentConfiguration {

  @Bean
  PaymentProvider paymentProvider(StripeProperties stripe, RestClient.Builder http) {
    return stripe.isActive() ? new StripePaymentProvider(stripe, http) : new DemoPaymentProvider();
  }

}
