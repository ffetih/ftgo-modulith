package io.github.ffetih.ftgo.tracking;

import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The browsers that are listening to this application now. An open stream needs a connection, but no thread. */
@Component
class TrackingStreams {

  /** After this time the browser connects again by itself. */
  private static final Duration LONGEST_STREAM = Duration.ofMinutes(30);

  private final Map<Long, Set<Stream>> streams = new ConcurrentHashMap<>();

  private final TrackingRepository repository;

  TrackingStreams(TrackingRepository repository) {
    this.repository = repository;
  }

  /** Listens first and reads then, so nothing can happen in between that nobody sees. */
  public SseEmitter open(long orderId) {
    var stream = new Stream(orderId, new SseEmitter(LONGEST_STREAM.toMillis()));
    streams.compute(orderId, (id, others) -> {
      var all = others == null ? ConcurrentHashMap.<Stream>newKeySet() : others;
      all.add(stream);
      return all;
    });
    stream.emitter.onCompletion(() -> remove(stream));
    stream.emitter.onTimeout(stream.emitter::complete);
    stream.emitter.onError(error -> remove(stream));
    try {
      stream.sendPicture();
    } catch (RuntimeException e) {
      // nobody gets this stream, so nobody would ever close it
      remove(stream);
      throw e;
    }
    return stream.emitter;
  }

  /** In another thread, because a browser with a slow network must not stop the work. */
  @Async
  public void refresh(long orderId) {
    streams.getOrDefault(orderId, Set.of()).forEach(Stream::sendPicture);
  }

  @Async
  public void refreshAll() {
    streams.values().forEach(all -> all.forEach(Stream::sendPicture));
  }

  /** Something small from time to time. Without it, a proxy closes the stream, and we do not see who has gone. */
  @Async
  @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT20S")
  public void keepAlive() {
    streams.values().forEach(all -> all.forEach(Stream::sendNothing));
  }

  /** Or the application would wait for the open streams before it stops. The browsers connect again. */
  @EventListener(ContextClosedEvent.class)
  public void closeAll() {
    streams.values().forEach(all -> all.forEach(stream -> stream.emitter.complete()));
  }

  private void remove(Stream stream) {
    streams.computeIfPresent(stream.orderId, (id, all) -> {
      all.remove(stream);
      return all.isEmpty() ? null : all;
    });
  }

  private class Stream {

    private final long orderId;

    private final SseEmitter emitter;

    Stream(long orderId, SseEmitter emitter) {
      this.orderId = orderId;
      this.emitter = emitter;
    }

    /** One at a time, and reads inside: an older picture can never come after a newer one. */
    synchronized void sendPicture() {
      var tracking = repository.find(orderId);
      send(SseEmitter.event().name("tracking").data(tracking, MediaType.APPLICATION_JSON));
      if (tracking.finished()) {
        emitter.complete();
      }
    }

    synchronized void sendNothing() {
      send(SseEmitter.event().comment("still here"));
    }

    private void send(SseEmitter.SseEventBuilder event) {
      try {
        emitter.send(event);
      } catch (IOException | IllegalStateException e) {
        // the browser has gone, or the stream is already closed
        remove(this);
      }
    }

  }

}
