/**
 * Brings news to people who do not look at the page. Now it is a mail with the statement of a month, and one with
 * a code that confirms the address for it.
 */
@ApplicationModule(allowedDependencies = {"report", "restaurant"})
package io.github.ffetih.ftgo.notification;

import org.springframework.modulith.ApplicationModule;
