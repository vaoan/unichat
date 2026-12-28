package app.unichat.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A role of {@link Core} the core keeps to itself: what its window roles are made of (the AI's prompts and programs,
 * the learned style, the stores behind the settings' pages, the sign-ins' cookies). Never served over the wire nor
 * written in the contract: a window does what these do through the window role that checks what it asks
 * ({@code wire/CoreRoles}, {@code WebUsageTest.everyRoleServedIsOneAWindowUses}), and the UI never names one
 * ({@code ArchitectureTest.theUiNeverReachesTheCoresOwnRoles}).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface CoreOnly {}
