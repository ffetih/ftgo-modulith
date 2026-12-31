/**
 * What the consumer sees while waiting. It only listens, nobody knows about it.
 */
@ApplicationModule(allowedDependencies = {"order", "payment", "courier"})
package io.github.ffetih.ftgo.tracking;

import org.springframework.modulith.ApplicationModule;
