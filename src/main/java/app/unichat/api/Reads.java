package app.unichat.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A role's method that only reads: asking it changes nothing in the core, so a window over the wire waits for it only a
 * short while (a stuck core is a read that failed, never a window held) and asks once more when the connection it went
 * on was dead. A method without it is a write: waited for longer, and never asked twice.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Reads {}
