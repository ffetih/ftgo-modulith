package io.github.ffetih.ftgo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Every package next to this class is a module. What a module may use is written in its package-info.java. */
@SpringBootApplication
public class FtgoApplication {

  public static void main(String[] args) {
    SpringApplication.run(FtgoApplication.class, args);
  }

}
