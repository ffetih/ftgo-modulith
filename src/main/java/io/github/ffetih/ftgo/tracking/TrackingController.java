package io.github.ffetih.ftgo.tracking;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** For an unknown order the list is empty. It can also be a new one, and its first event comes in a moment. */
@RestController
@RequestMapping("/tracking")
class TrackingController {

  private final TrackingRepository repository;

  private final TrackingStreams streams;

  TrackingController(TrackingRepository repository, TrackingStreams streams) {
    this.repository = repository;
    this.streams = streams;
  }

  @GetMapping("/{orderId}")
  Tracking get(@PathVariable("orderId") long orderId) {
    return repository.find(orderId);
  }

  @GetMapping(path = "/{orderId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  ResponseEntity<SseEmitter> stream(@PathVariable("orderId") long orderId) {
    return ResponseEntity.ok()
        // nginx would collect the messages and send them together, much too late
        .header("X-Accel-Buffering", "no")
        .body(streams.open(orderId));
  }

}
