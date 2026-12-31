package io.github.ffetih.ftgo.review;

import io.github.ffetih.ftgo.TestDatabase;
import io.github.ffetih.ftgo.courier.DeliveryArrived;
import io.github.ffetih.ftgo.order.Orders;
import io.github.ffetih.ftgo.review.ReviewRepository.Review;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.Scenario;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static io.github.ffetih.ftgo.TestUsers.consumer;
import static io.github.ffetih.ftgo.TestUsers.restaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Starts only this module. The orders are not there, the test says whose they are. */
@ApplicationModuleTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
class ReviewModuleTests {

  private static final Instant NOW = Instant.parse("2027-01-01T19:00:00Z");

  @MockitoBean
  private Orders orders;

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private ReviewRepository repository;

  @Autowired
  private JdbcClient jdbc;

  @BeforeEach
  void startWithNothing() {
    jdbc.sql("truncate reviews.reviews, reviews.deliveries").update();
    when(orders.restaurantOfMyOrder(1, "ada")).thenReturn(Optional.of(7L));
  }

  @Test
  void waitsUntilTheFoodHasArrived(Scenario scenario) {
    assertThat(review("ada", 5, "Great")).hasStatus(HttpStatus.CONFLICT);

    scenario.publish(new DeliveryArrived(1, NOW))
        .andWaitForStateChange(() -> repository.isDelivered(1), delivered -> delivered)
        .andVerify(delivered -> assertThat(review("ada", 5, "  Great  ")).hasStatus(HttpStatus.CREATED));

    assertThat(mvc.get().uri("/reviews/1").with(consumer("ada"))).hasStatusOk().bodyJson().isLenientlyEqualTo("""
        {"stars": 5, "comment": "Great"}""");
  }

  @Test
  void takesOneReviewForOneOrder() {
    repository.addDelivery(1, NOW);
    repository.addDelivery(1, NOW);
    assertThat(review("ada", 5, "Great")).hasStatus(HttpStatus.CREATED);

    assertThat(review("ada", 1, "Oh no")).hasStatus(HttpStatus.CONFLICT);

    assertThat(repository.find(1).orElseThrow().stars()).isEqualTo(5);
  }

  @Test
  void isOnlyForWhoHasOrdered() {
    repository.addDelivery(1, NOW);

    assertThat(review("somebody else", 1, "Bad")).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/reviews/1").with(consumer("somebody else"))).hasStatus(HttpStatus.NOT_FOUND);
    assertThat(mvc.get().uri("/reviews/1").with(restaurant("ada"))).hasStatus(HttpStatus.FORBIDDEN);
  }

  @Test
  void refusesOtherStars() {
    repository.addDelivery(1, NOW);

    for (var stars : List.of(0, 6)) {
      assertThat(review("ada", stars, "Hm")).as("%d stars", stars).hasStatus(HttpStatus.BAD_REQUEST);
    }
    assertThat(review("ada", 5, "x".repeat(501))).hasStatus(HttpStatus.BAD_REQUEST);
  }

  @Test
  void showsEverybodyHowARestaurantIs() {
    add(1, 7, 5, "Great");
    add(2, 7, 4, null);
    add(3, 7, 4, "Good");
    add(4, 8, 1, "Cold");

    // 13 / 3 = 4.33, and restaurant 9 has no review yet
    assertThat(mvc.get().uri("/reviews/ratings?restaurant=7&restaurant=8&restaurant=9")).hasStatusOk().bodyJson()
        .isStrictlyEqualTo("""
            [
              {"restaurantId": 7, "average": 4.3, "count": 3},
              {"restaurantId": 8, "average": 1.0, "count": 1}
            ]""");
    assertThat(mvc.get().uri("/reviews?restaurantId=7")).hasStatusOk()
        .bodyJson().extractingPath("$[*].comment").asArray().containsExactly("Good", null, "Great");
  }

  private void add(long orderId, long restaurantId, int stars, String comment) {
    repository.addDelivery(orderId, NOW);
    repository.add(orderId, restaurantId, new Review(stars, comment, NOW.plusSeconds(orderId)));
  }

  private MvcTestResult review(String user, int stars, String comment) {
    return mvc.post().uri("/reviews").with(consumer(user)).contentType(MediaType.APPLICATION_JSON).content("""
        {"orderId": 1, "stars": %d, "comment": "%s"}""".formatted(stars, comment)).exchange();
  }

}
