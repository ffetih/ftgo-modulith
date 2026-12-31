/**
 * The order and its states, from the basket to the kitchen.
 */
@ApplicationModule(allowedDependencies = {"consumer", "restaurant", "payment"})
package io.github.ffetih.ftgo.order;

import org.springframework.modulith.ApplicationModule;
