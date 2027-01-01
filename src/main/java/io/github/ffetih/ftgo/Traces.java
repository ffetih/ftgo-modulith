package io.github.ffetih.ftgo;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.modulith.observability.ModulithContext;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * What does not go into Jaeger. Everything else does, without any code: each request, each step into another module,
 * and each call to Stripe.
 */
@Configuration(proxyBeanMethods = false)
class Traces {

  /** Kubernetes asks every few seconds if we live, and a live page stays open for half an hour. */
  @Bean
  ObservationPredicate noHealthChecksAndNoStreams() {
    return (name, context) -> {
      if (context instanceof ServerRequestObservationContext request && request.getCarrier() != null) {
        var path = request.getCarrier().getRequestURI();
        return !path.startsWith("/actuator") && !path.endsWith("/stream");
      }
      return true;
    };
  }

  /** What a clock starts is not interesting. If it finds work, that work has its own trace. */
  @Bean
  ObservationPredicate nothingFromTheClock() {
    return (name, context) -> !(context instanceof ModulithContext module
        && module.getInvocation().getMethod().isAnnotationPresent(Scheduled.class));
  }

}
