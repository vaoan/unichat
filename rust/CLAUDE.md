# rust — notes for Claude

The Rust core and, later, the Slint window. The design, the order of the ports and how parity is proved are in
`docs/superpowers/specs/2026-12-29-rust-core-slint-window-design.md`. The Java core and the Java window stay, both
working, until the end.

- **`core/` (`unichat-core`).** It serves the window protocol (`docs/PROTOCOL.md`) on the loopback address at a port
  of its own, and says where on its first line of output. Its guard is the Java core's (`guard::ours`: Host, Origin).
  Whatever it hasn't ported it forwards, request for request, to the Java core given by `--forward-to`
  (`forward.rs`); only `Host` and `Origin` are renamed, and hop-by-hop headers are left out. It ends when its input
  ends, so it never outlives what started it.
- **`contract/` (`unichat-contract`).** The contract's version, every served role's methods (`METHODS`, `overloads`)
  and every `$defs` record, enum and family as a serde type, generated from `wire/contract.json` into
  `contract/src/generated/` and committed. `cargo test` fails when they differ (as `ContractTest` does), and reads
  every example of the contract into its type and back. After the contract changes:
  `UNICHAT_CONTRACT=write cargo test -p unichat-contract`.
- **What Rust answers itself** is `ported::PORTED` (now `texts.text`); `route.rs` reads each small `POST /rpc` call
  (up to 64 KiB, with a length) and forwards everything else unread. A ported method answers only a call it can answer
  exactly (the values its contract takes, as a list); any other goes to the Java core as it came, which then gives its
  own error. Answers are written as Jackson writes them (`rpc::json_string`: `\u001F` in capitals). The texts come
  from the Java core's bundles, built in by `core/build.rs` from `src/main/resources/app/unichat/i18n` (each
  `messages_<lang>.properties` a language), read as Java's `Properties` reads them (`properties.rs`).
- **The tally.** With `--tally <file>` the core writes, when it ends, the methods it ports and how many calls it
  answered, forwarded and asked of the Java core, by `role.method`. `RustCore.close` reads it, and a ported method
  forwarded fails the test that ended it, so the whole over-the-wire suite proves none reached Java.
  `RustTextsParityTest` compares `texts.text` byte for byte with the Java core for every key in both languages.
- **Parity.** A role counts as ported only when the over-the-wire suite passes through the Rust core:
  `cargo build --release` in `rust/`, then
  `./mvnw test -Pover-the-wire -Dunichat.rustCore=$PWD/rust/target/release/unichat-core` (`src/test/.../RustCore.java`,
  `OverTheWire`).
- **Commands, from `rust/`.** Like Maven, they go through `one-suite.sh` on this Mac:
  - `cargo test`;
  - `cargo clippy --all-targets -- -D warnings`;
  - `cargo fmt --check`.
  CI's `rust` job (`build.yml`) runs all three on Linux, macOS and Windows, with no token scope.
- **Toolchain.** `rust-toolchain.toml` pins it. On this Mac, rustup is at `/opt/homebrew/opt/rustup/bin`.
- **Rules, as in Java:**
  - files under 800 lines, functions under 100 (clippy's `too_many_lines`);
  - `unsafe` is forbidden;
  - no `unwrap` or `expect` outside tests;
  - one responsibility per module;
  - every fix gets a test watched failing first and a line below.

## Shared state, while the Java core runs as the child
- **One owner per piece of state: whoever holds its writers.** Every writer of what the leaves read is in the Java
  core today: the person's language (`I18n.use`, from the settings, the cloud's adoption, the window's `LookFollower`
  and tests), the preferences (the settings' pages, the cloud, `Core.use`), and the `keys`, `look` and `preferences`
  roles themselves (`Core.use` swaps them; tests do). So the Java core owns them all.
- **Rust ports the logic and reads that state at each call, from its owner** (`forward::ask`, with the window's own
  headers): never a copy, never a cache. A cache would follow the owner's change events, which come after the change,
  so a call in between would read the old value. Read per call, the answer is as fresh as the Java core's own (each
  reads the state once, during the call). The ask also runs the Java core's checks for that window (token, contract,
  window id): when it is refused, the call goes to the Java core as it came, which refuses it in its own words.
- **Ownership moves with the writers.** When `settings` moves (step 5), Rust holds the preferences and the language,
  the Java child gets a `Preferences` that reads Rust's role over the protocol and hears its changes on `/events`, and
  the asks go. Until then, nothing in Rust holds state the Java core reads.
- **Forwarded for now, and why:**
  - `texts.language`: the Java core's `I18n.locale()`, written only there. `texts.text` asks it.
  - `keys`: the Java core serves whatever `Core.keys()` is (in tests `Keys.NONE`, or `MovedKeys`), so a Rust `KeyMap`
    would give keys where Java gives none. `bindings` also writes `Set.copyOf` sets, whose order the JVM salts per
    run, so it can't match byte for byte; and each of `KeyMap`'s answers re-follows preferences swapped meanwhile
    (`follow()`), which Rust can't do for it. It moves with the preferences.
  - `preferences`: Java's state, written by Java. Each read would be an ask of the same value, so forwarding it is
    already the read.
  - `look`: built from the preferences, the computer's settings (contrast, motion) and the AI's, all Java's; its
    `onChanged` follows their changes.
  - `commands`: `find` searches the session's chats and `run` moves the window's place: the session's, step 3–4.

## Lessons
- Each forwarded call opened its own connection to the Java core, and the over-the-wire suite ran the Mac out of ports ("Can't assign requested address", 209 errors). `Upstream` keeps a pooled client (`hyper_util` legacy `Client`); `calls_one_after_another_reuse_the_connection_to_the_java_core` counts them.
- The generated contract crate failed clippy (`too_many_lines` on a 220-arm `match`) and `cargo fmt --check` (long
  lines): generate tables (`ROUND_TRIPS`, `METHODS` as consts), not long functions, and keep `mod generated` under
  `#[rustfmt::skip]`, as the test compares its bytes. When the generator renames what the tests use, the crate can't
  compile to write itself: put the new name in the generated file by hand once, then run `UNICHAT_CONTRACT=write`.
- `texts.text` wrote 🎉 as its four UTF-8 bytes and the Java core as `\uD83C\uDF89`: Jackson's UTF-8 writer writes a
  character past the first plane as its two surrogates, escaped (`RustTextsParityTest`, `chatList.empty.allRead`).
  `rpc::json_string` does the same (`a_character_past_the_first_plane_is_its_surrogates_escaped_as_jackson_writes_it`).
  An answer is compared with the Java core's bytes, never with what serde would write.
