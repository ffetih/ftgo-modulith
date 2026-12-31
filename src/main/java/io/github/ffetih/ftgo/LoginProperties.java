package io.github.ffetih.ftgo;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/**
 * @param issuer who makes the tokens. All other addresses are found there, we know nothing else about it.
 * @param clients the applications whose tokens we take. The issuer can also have others, which are not for us.
 */
@ConfigurationProperties("ftgo.login")
record LoginProperties(String issuer, Set<String> clients) {
}
