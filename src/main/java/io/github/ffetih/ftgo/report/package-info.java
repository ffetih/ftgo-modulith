/**
 * What the people in the office see. It only listens, nobody knows about it.
 */
@ApplicationModule(allowedDependencies = {"order", "payment", "courier"})
package io.github.ffetih.ftgo.report;

import org.springframework.modulith.ApplicationModule;
