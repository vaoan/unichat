/**
 * What crosses between the window and the core: small roles and the plain records they take and give. The window knows
 * the core only through these (docs/ARCHITECTURE.md, "The boundary"); the core's classes implement them. Uses only
 * {@code model} and {@code support}. Null is never a value here unless a type says {@code @Nullable}.
 */
@NullMarked
package app.unichat.api;

import org.jspecify.annotations.NullMarked;
