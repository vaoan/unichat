#!/bin/sh
# Builds a native Unichat app for the current OS with jpackage (JDK 25+).
#   macOS: release/Unichat.app (+ .dmg)   Linux: release/unichat (+ .deb when dpkg is available)
set -e
cd "$(dirname "$0")"
# The version is the pom's (also the app's: support/AppVersion), so a release changes it in one place.
# The oldest macOS the app runs on (whisper-cli's Metal needs 13.3): every binary inside is built for it, and
# native/check-macos-min.sh refuses a package where one needs more.
export MACOS_MIN=13.3
VERSION="$(sed -n 's:^  <version>\(.*\)</version>:\1:p' pom.xml | head -1)"
./mvnw -q -DskipTests package
rm -rf target/pkg release && mkdir -p target/pkg release
cp target/unichat.jar LICENSE THIRD-PARTY.md target/pkg/
# The local server's homeserver ships inside the app (Contents/app/server/tuwunel; see LocalServer): the one
# natives.yml built (native/fetch-natives.sh), or TUWUNEL_BIN=<path to a tuwunel built at the versions.env tag>.
if [ -n "${TUWUNEL_BIN:-}" ]; then
  # Separate lines: set -e lets a failure in the middle of an && list through, which shipped an app without it.
  mkdir -p target/pkg/server
  cp "$TUWUNEL_BIN" target/pkg/server/tuwunel
  chmod 755 target/pkg/server/tuwunel
elif [ "$(uname -s)" = Darwin ]; then
  native/fetch-natives.sh tuwunel-darwin-arm64 target/pkg/server/tuwunel \
    || echo "Warning: without tuwunel the app has no local server (external servers only)." >&2
fi
# macOS menu-bar item and system notifications: native helper (Contents/app/native/UnichatBar.app); without swiftc
# the Java tray icon and Unichat's own notification cards are used.
if [ "$(uname -s)" = Darwin ] && command -v swiftc >/dev/null; then
  mkdir -p target/pkg/native && native/build-bar.sh "$PWD/target/pkg/native/UnichatBar.app" >/dev/null
fi
# macOS bridges link libolm (Homebrew dropped it): ship ours (native/build-libolm.sh).
if [ "$(uname -s)" = Darwin ]; then
  LIBOLM="${LIBOLM:-$HOME/Library/Caches/unichat-build/olm/libolm.3.dylib}"
  [ -f "$LIBOLM" ] || ! command -v cmake >/dev/null || native/build-libolm.sh "$(dirname "$LIBOLM")" >/dev/null
  if [ -f "$LIBOLM" ]; then
    mkdir -p target/pkg/server && cp "$LIBOLM" target/pkg/server/libolm.3.dylib
  else
    echo "Warning: libolm is missing (native/build-libolm.sh); the bridges won't start." >&2
  fi
fi
# macOS: JavaFX's Glass with Unichat's patch (native/patches/javafx): a closed window's layer and IOSurfaces are freed.
# JavaFX loads a libglass.dylib sitting next to unichat.jar (Contents/app) before its own; without it, its own is used.
if [ "$(uname -s)" = Darwin ]; then
  if native/build-glass.sh "$PWD/target/pkg/libglass.dylib" >/dev/null; then
    # The modified library's corresponding source is the upstream tag plus this patch (THIRD-PARTY.md): it ships with it.
    mkdir -p target/pkg/licenses && cp native/patches/javafx/*.patch target/pkg/licenses/
  elif [ -n "${REQUIRE_GLASS:-}" ]; then
    echo "Error: libglass.dylib could not be built (native/build-glass.sh) and REQUIRE_GLASS is set." >&2
    exit 1
  else
    echo "Warning: without the patched libglass, each closed window keeps its IOSurfaces (hundreds of MB) until the app quits." >&2
  fi
fi
# Animated stickers for chats that only take WebP (WhatsApp): libwebp's gif2webp (see StickerConverter).
if [ "$(uname -s)" = Darwin ]; then
  mkdir -p target/pkg/server
  native/build-gif2webp.sh "$PWD/target/pkg/server/gif2webp" "$PWD/target/pkg/server/anim_dump" "$PWD/target/pkg/server/img2webp" || echo "Warning: without gif2webp, animated stickers go to WhatsApp as still images." >&2
  # Telegram's animated stickers (Lottie): drawn and made WebP with LottieConverter (video/LottieStickers).
  native/build-lottie.sh "$PWD/target/pkg/server/lottieconverter" \
    || echo "Warning: without lottieconverter, Telegram's animated stickers can't be shown nor sent to other networks." >&2
  # Voice notes to text (stt/Transcriber); the model is downloaded by the app on first use.
  mkdir -p target/pkg/server/whisper
  native/build-whisper.sh "$PWD/target/pkg/server/whisper/whisper-cli" \
    || echo "Warning: without whisper, voice notes can't be transcribed (except with your own command)." >&2
fi

# The window's JVM (the core is a launcher of its own, UnichatCore, with its own options: packaging/core-launcher.properties):
# a 1 GB ceiling, and G1 gives back what it no longer uses (a collection when idle for a minute, at most 35 %
# of the heap free after one): with Java's defaults it kept the whole 1 GB for ~265 MB live (PackagingJvmTest, package.ps1).
# G1's own memory as the core's: a 1 MB starting marking stack, two GC threads, one concurrent (22 MB instead of 60,
# measured headless over 300 chats; young pauses 8 ms at the median). A collection asked for runs concurrently, with no
# long pause: the one that closes a disposed player's file on Windows (ui/media/FileRelease).
COMMON="--name Unichat --app-version $VERSION --vendor Unichat --input target/pkg --main-jar unichat.jar
  --main-class app.unichat.Launcher --dest release --java-options -Xmx1g --java-options -XX:G1PeriodicGCInterval=60000
  --java-options -XX:MinHeapFreeRatio=15 --java-options -XX:MaxHeapFreeRatio=35
  --java-options -XX:MarkStackSize=1m --java-options -XX:ParallelGCThreads=2 --java-options -XX:ConcGCThreads=1
  --java-options -XX:+ExplicitGCInvokesConcurrent
  --add-launcher UnichatCore=packaging/core-launcher.properties"

# The core's launcher got its own JVM's options, not the window's (jpackage replaces them; PackagingJvmTest).
core_jvm_check() {
  grep -q -- "-Xmx512m" "$1" && ! grep -q -- "-Xmx1g" "$1" || { echo "$1 lacks the core's JVM options" >&2; exit 1; }
}

case "$(uname -s)" in
  Darwin)
    ICONSET=target/Unichat.iconset && mkdir -p "$ICONSET"
    R=src/main/resources/app/unichat/icons
    for s in 16 32 128 256 512; do
      cp "$R/app-$s.png" "$ICONSET/icon_${s}x${s}.png"
      d=$((s * 2)); [ -f "$R/app-$d.png" ] && cp "$R/app-$d.png" "$ICONSET/icon_${s}x${s}@2x.png"
    done
    iconutil -c icns "$ICONSET" -o target/Unichat.icns
    jpackage $COMMON --type app-image --icon target/Unichat.icns --mac-package-identifier app.unichat
    core_jvm_check release/Unichat.app/Contents/app/UnichatCore.cfg
    # A menu bar app: no Dock icon at launch nor among the Dock's recent apps (Ajustes can show one, see ui/desktop/DockIcon).
    plutil -insert LSUIElement -bool true release/Unichat.app/Contents/Info.plist
    # The oldest macOS it runs on is the newest any binary inside asks for (whisper-cli: 13.3); jpackage says 10.11.
    plutil -replace LSMinimumSystemVersion -string "$MACOS_MIN" release/Unichat.app/Contents/Info.plist
    native/check-macos-min.sh release/Unichat.app "$MACOS_MIN"
    codesign --force --deep -s - release/Unichat.app
    jpackage --type dmg --name Unichat --app-version $VERSION --vendor Unichat --dest release --app-image release/Unichat.app || echo "dmg skipped"
    ;;
  *)
    jpackage $COMMON --type app-image --icon src/main/resources/app/unichat/icons/app-256.png
    core_jvm_check release/Unichat/lib/app/UnichatCore.cfg
    command -v dpkg >/dev/null && jpackage $COMMON --type deb --icon src/main/resources/app/unichat/icons/app-256.png \
      --linux-shortcut --linux-menu-group Network || true
    ;;
esac
ls -la release
