package io.github.ffetih.ftgo.payment;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Behaves like the small part of Stripe that we use, and can also do what the real one does only on a bad day. */
public class FakeStripe implements AutoCloseable {

  /** What goes wrong with the next request that moves money. The money has moved in both cases. */
  enum Trouble { NONE, NO_ANSWER, ERROR_500 }

  private final HttpServer server;

  private final Map<String, Intent> intents = new ConcurrentHashMap<>();

  private final AtomicInteger numbers = new AtomicInteger();

  private volatile Trouble next = Trouble.NONE;

  private FakeStripe(HttpServer server) {
    this.server = server;
  }

  public static FakeStripe start() {
    try {
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      var stripe = new FakeStripe(server);
      server.createContext("/", stripe::handle);
      server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      server.start();
      return stripe;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  public String url() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  @Override
  public void close() {
    server.stop(0);
  }

  void nextTime(Trouble trouble) {
    next = trouble;
  }

  Intent intent(String id) {
    return intents.get(id);
  }

  private void handle(HttpExchange exchange) throws IOException {
    var form = parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    var path = exchange.getRequestURI().getPath().split("/");
    var post = exchange.getRequestMethod().equals("POST");
    var key = exchange.getRequestHeaders().getFirst("Authorization");

    if (key == null || !key.startsWith("Bearer sk_test_")) {
      answer(exchange, 401, error("invalid_request_error", null, null));
    } else if (post && path.length == 3 && path[2].equals("payment_intents")) {
      var id = "pi_" + numbers.incrementAndGet();
      var intent = new Intent(id, Long.parseLong(form.get("amount")), form.get("currency"));
      intents.put(id, intent);
      answer(exchange, 200, intent.toJson());
    } else if (post && path.length == 5 && path[4].equals("confirm")) {
      confirm(exchange, intents.get(path[3]), form.get("payment_method"));
    } else if (post && path.length == 3 && path[2].equals("refunds")) {
      refund(exchange, intents.get(form.get("payment_intent")));
    } else if (!post && path.length == 4 && intents.containsKey(path[3])) {
      answer(exchange, 200, intents.get(path[3]).toJson());
    } else {
      answer(exchange, 404, error("invalid_request_error", "resource_missing", null));
    }
  }

  private void confirm(HttpExchange exchange, Intent intent, String card) throws IOException {
    synchronized (intent) {
      if (intent.status.equals("succeeded")) {
        answer(exchange, 400, error("invalid_request_error", "payment_intent_unexpected_state", null));
      } else if (!card.startsWith("pm_card_")) {
        answer(exchange, 400, error("invalid_request_error", "resource_missing", "payment_method"));
      } else if (card.contains("Declined") || card.contains("authenticationRequired")) {
        intent.attempts++;
        intent.lastError = card.contains("Declined") ? "card_declined" : "authentication_required";
        answerWithTrouble(exchange, 402, error("card_error", intent.lastError, null));
      } else {
        intent.attempts++;
        intent.status = "succeeded";
        answerWithTrouble(exchange, 200, intent.toJson());
      }
    }
  }

  private void refund(HttpExchange exchange, Intent intent) throws IOException {
    synchronized (intent) {
      if (intent.refunds > 0) {
        answer(exchange, 400, error("invalid_request_error", "charge_already_refunded", null));
      } else {
        intent.refunds++;
        answerWithTrouble(exchange, 200, "{\"id\": \"re_1\", \"object\": \"refund\", \"status\": \"succeeded\"}");
      }
    }
  }

  private void answerWithTrouble(HttpExchange exchange, int status, String body) throws IOException {
    var trouble = next;
    next = Trouble.NONE;
    switch (trouble) {
      case NONE -> answer(exchange, status, body);
      case NO_ANSWER -> exchange.close();
      case ERROR_500 -> answer(exchange, 500, error("api_error", null, null));
    }
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  private static String error(String type, String code, String param) {
    return "{\"error\": {\"type\": %s, \"code\": %s, \"param\": %s}}".formatted(json(type), json(code), json(param));
  }

  private static String json(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }

  private static Map<String, String> parse(String form) {
    var fields = new HashMap<String, String>();
    for (var field : form.split("&")) {
      var parts = field.split("=", 2);
      if (parts.length == 2) {
        fields.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
            URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
      }
    }
    return fields;
  }

  static class Intent {

    final String id;

    final long amount;

    final String currency;

    volatile String status = "requires_payment_method";

    volatile String lastError;

    volatile int attempts;

    volatile int refunds;

    Intent(String id, long amount, String currency) {
      this.id = id;
      this.amount = amount;
      this.currency = currency;
    }

    String toJson() {
      return "{\"id\": %s, \"object\": \"payment_intent\", \"status\": %s, \"last_payment_error\": %s}".formatted(
          json(id), json(status), lastError == null ? "null" : "{\"code\": " + json(lastError) + "}");
    }

  }

}
