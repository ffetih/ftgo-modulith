/**
 * What the people in the office see. It listens to the others, and nobody knows about it.
 */
@ApplicationModule(allowedDependencies = {"order", "payment", "courier", "restaurant"})
package io.github.ffetih.ftgo.report;

import org.springframework.modulith.ApplicationModule;
