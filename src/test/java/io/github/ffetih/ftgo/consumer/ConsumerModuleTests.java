package io.github.ffetih.ftgo.consumer;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.shared.Money;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Starts only this module. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ConsumerModuleTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private Consumers consumers;

  @Autowired
  private ConsumerRepository repository;

  @Test
  void createsAConsumerAndReadsItBack() {
    var created = mvc.post().uri("/consumers").contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"firstName": "Ada", "lastName": "Yilmaz"}""")
        .exchange();

    assertThat(created).hasStatus(HttpStatus.CREATED);
    assertThat(mvc.get().uri(created.getResponse().getHeader("Location")))
        .hasStatusOk()
        .bodyJson()
        .isLenientlyEqualTo("""
            {"firstName": "Ada", "lastName": "Yilmaz", "orderLimit": 500.00}""");
  }

  @Test
  void refusesAConsumerWithoutAName() {
    assertThat(mvc.post().uri("/consumers").contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"firstName": " ", "lastName": "Yilmaz"}"""))
        .hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void doesNotFindAnUnknownConsumer() {
    assertThat(mvc.get().uri("/consumers/999999")).hasStatus(HttpStatus.NOT_FOUND);
  }

  @Test
  void allowsAnOrderUpToTheLimit() {
    long id = repository.save(new Consumer("Ada", "Yilmaz")).getId();

    assertThatCode(() -> consumers.checkOrder(id, Money.of("500.00"))).doesNotThrowAnyException();
    assertThatThrownBy(() -> consumers.checkOrder(id, Money.of("500.01")))
        .isInstanceOf(OrderLimitExceededException.class);
  }

  @Test
  void refusesAnOrderOfAnUnknownConsumer() {
    assertThatThrownBy(() -> consumers.checkOrder(999999, Money.of("1")))
        .isInstanceOf(ConsumerNotFoundException.class);
  }

}
