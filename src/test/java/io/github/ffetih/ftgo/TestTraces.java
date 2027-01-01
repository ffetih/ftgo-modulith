package io.github.ffetih.ftgo;

import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.util.List;

/** Jaeger for a person who looks at it, at http://localhost:8097. The tests do not need it. */
@TestConfiguration(proxyBeanMethods = false)
class TestTraces {

  private static final int OTLP = 4318;

  private static final int PAGE = 16686;

  /**
   * With this name Spring Boot knows how to send traces there. A property with the address would come too late: the web
   * server starts before, and it already needs to know where they go.
   */
  @Bean
  @ServiceConnection(name = "otel/opentelemetry-collector-contrib", type = OtlpTracingConnectionDetails.class)
  GenericContainer<?> jaeger() {
    var container = new GenericContainer<>("jaegertracing/jaeger:2.23.0")
        .withExposedPorts(OTLP, PAGE)
        .waitingFor(Wait.forHttp("/").forPort(PAGE));
    container.setPortBindings(List.of("8097:" + PAGE));
    return container;
  }

}
