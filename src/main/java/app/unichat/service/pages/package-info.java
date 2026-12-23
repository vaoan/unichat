/**
 * The settings pages as the core draws them for every window ({@link app.unichat.api.SettingsPages}): one class per
 * page, each a {@link app.unichat.service.pages.Form} whose items carry what applies them, and the steps a page goes
 * through (asking twice, the vault's, a recovery code, choosing a folder). Null is never a value here unless a type says
 * {@code @Nullable}; NullAway checks it at compile time.
 */
@NullMarked
package app.unichat.service.pages;

import org.jspecify.annotations.NullMarked;
