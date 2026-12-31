package io.github.ffetih.ftgo.review;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
class ReviewRepository {

  private static final RowMapper<Review> REVIEW = (row, number) -> new Review(
      row.getInt("stars"), row.getString("comment"), row.getTimestamp("created_at").toInstant());

  private final JdbcClient jdbc;

  ReviewRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The same event can come twice. */
  void addDelivery(long orderId, Instant at) {
    jdbc.sql("insert into reviews.deliveries (order_id, delivered_at) values (:orderId, :at) on conflict do nothing")
        .param("orderId", orderId)
        .param("at", at.atOffset(ZoneOffset.UTC))
        .update();
  }

  boolean isDelivered(long orderId) {
    return jdbc.sql("select exists (select from reviews.deliveries where order_id = :orderId)")
        .param("orderId", orderId)
        .query(Boolean.class)
        .single();
  }

  /** Returns false when this order already has a review. */
  boolean add(long orderId, long restaurantId, Review review) {
    return jdbc.sql("""
            insert into reviews.reviews (order_id, restaurant_id, stars, comment, created_at)
            values (:orderId, :restaurantId, :stars, :comment, :at)
            on conflict do nothing""")
        .param("orderId", orderId)
        .param("restaurantId", restaurantId)
        .param("stars", review.stars())
        .param("comment", review.comment())
        .param("at", review.at().atOffset(ZoneOffset.UTC))
        .update() > 0;
  }

  Optional<Review> find(long orderId) {
    return jdbc.sql("select stars, comment, created_at from reviews.reviews where order_id = :orderId")
        .param("orderId", orderId)
        .query(REVIEW)
        .optional();
  }

  List<Review> newestOf(long restaurantId) {
    return jdbc.sql("""
            select stars, comment, created_at from reviews.reviews
            where restaurant_id = :restaurantId
            order by created_at desc
            limit 20""")
        .param("restaurantId", restaurantId)
        .query(REVIEW)
        .list();
  }

  /** Without the restaurants that have no review yet. */
  List<Rating> ratingsOf(Collection<Long> restaurantIds) {
    return jdbc.sql("""
            select restaurant_id, round(avg(stars), 1) as average, count(*) as reviews from reviews.reviews
            where restaurant_id in (:restaurantIds)
            group by restaurant_id
            order by restaurant_id""")
        .param("restaurantIds", restaurantIds)
        .query((row, number) ->
            new Rating(row.getLong("restaurant_id"), row.getBigDecimal("average"), row.getLong("reviews")))
        .list();
  }

  /** It has no name in it, because everybody can read it. */
  record Review(int stars, String comment, Instant at) {
  }

  record Rating(long restaurantId, BigDecimal average, long count) {
  }

}
