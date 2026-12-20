/**
 * Media codecs: turning a file into frames (GIF, WebP, WebM, Lottie) or into a smaller or playable file, with the
 * bundled ffmpeg, libwebp and rlottie. Stateless tools, not the core: the window draws with them, and the core's
 * conversions for sending use them too; a window in another toolkit brings its own decoders. Uses only {@code support}
 * and {@code settings}. Null is never a value here unless a type says {@code @Nullable}.
 */
@NullMarked
package app.unichat.codec;

import org.jspecify.annotations.NullMarked;
