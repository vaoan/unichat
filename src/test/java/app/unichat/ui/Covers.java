package app.unichat.ui;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The controls a test presses as a person does ({@link Person}): each an entry of {@link ControlInventory}, the table
 * {@link ControlCoverageTest} holds every control of the Java window to.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Covers {
    /** Inventory keys: {@code <file under ui>:<label>}, {@code key:<KeyAction>} or {@code act:<Timeline.Act>}. */
    String[] value();
}
