package io.github.ffetih.ftgo;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters.ServerBuilder;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * JasperReports brings a library for XML. Spring finds it, and would then also answer in XML when somebody asks for it.
 * We promise only JSON.
 */
@Configuration(proxyBeanMethods = false)
class JsonOnly implements WebMvcConfigurer {

  @Override
  public void configureMessageConverters(ServerBuilder builder) {
    // the type in the list also has a charset, so "equals" does not find it
    builder.configureMessageConvertersList(converters -> converters.removeIf(converter ->
        converter.getSupportedMediaTypes().stream().anyMatch(MediaType.APPLICATION_XML::equalsTypeAndSubtype)));
  }

}
