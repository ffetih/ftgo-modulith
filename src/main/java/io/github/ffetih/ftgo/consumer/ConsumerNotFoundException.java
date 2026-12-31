package io.github.ffetih.ftgo.consumer;

public class ConsumerNotFoundException extends RuntimeException {

  ConsumerNotFoundException(long consumerId) {
    super("There is no consumer " + consumerId);
  }

}
