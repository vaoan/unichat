/**
 * What a window's message box does, as the core runs it for every window: the box itself ({@link
 * app.unichat.api.MessageBox}), served per window by {@link app.unichat.service.compose.Composing}. Null is never a value
 * here unless a type says {@code @Nullable}; NullAway checks it at compile time.
 */
@NullMarked
package app.unichat.service.compose;

import org.jspecify.annotations.NullMarked;
