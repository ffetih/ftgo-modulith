package io.github.ffetih.ftgo.tracking;

import org.postgresql.PGConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Tells all running applications that an order has changed. The browser of the consumer can be at another one than the
 * one where it has happened.
 *
 * <p>PostgreSQL brings the news. It keeps one connection busy for that, and forgets what it says while nobody listens.
 * So after each new start of listening we look at everything once.
 */
@Component
class TrackingNews implements SmartLifecycle {

  private static final Logger LOG = LoggerFactory.getLogger(TrackingNews.class);

  private static final int ONE_SECOND = 1000;

  /** A dead connection is as quiet as an order where nothing happens. So we ask after this many quiet seconds. */
  private static final int TOO_QUIET = 30;

  private final JdbcClient jdbc;

  private final DataSource database;

  private final TrackingStreams streams;

  private volatile boolean running;

  private Thread listener;

  TrackingNews(JdbcClient jdbc, DataSource database, TrackingStreams streams) {
    this.jdbc = jdbc;
    this.database = database;
    this.streams = streams;
  }

  /** It goes out with the commit of this transaction. Before that, nobody could read what is new. */
  void tell(long orderId) {
    jdbc.sql("select pg_notify('tracking', :orderId)").param("orderId", String.valueOf(orderId)).query(row -> {
    });
  }

  @Override
  public void start() {
    running = true;
    listener = Thread.ofPlatform().name("tracking-news").daemon().start(this::listenAlways);
  }

  @Override
  public void stop() {
    running = false;
    try {
      listener.join(5L * ONE_SECOND);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  private void listenAlways() {
    while (running) {
      try (var connection = database.getConnection()) {
        listen(connection);
      } catch (SQLException | RuntimeException e) {
        if (running) {
          LOG.warn("No news about orders, we try it again: {}", e.getMessage());
          pause();
        }
      }
    }
  }

  private void listen(Connection connection) throws SQLException {
    execute(connection, "listen tracking");
    try {
      streams.refreshAll();
      var news = connection.unwrap(PGConnection.class);
      var quiet = 0;
      while (running) {
        var messages = news.getNotifications(ONE_SECOND);
        if (messages != null && messages.length > 0) {
          quiet = 0;
          for (var message : messages) {
            streams.refresh(Long.parseLong(message.getParameter()));
          }
        } else if (++quiet >= TOO_QUIET) {
          quiet = 0;
          execute(connection, "select 1");
        }
      }
    } finally {
      // the connection goes back to the others
      execute(connection, "unlisten tracking");
    }
  }

  private static void execute(Connection connection, String sql) throws SQLException {
    try (var statement = connection.createStatement()) {
      statement.setQueryTimeout(5);
      statement.execute(sql);
    }
  }

  private static void pause() {
    try {
      Thread.sleep(ONE_SECOND);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

}
