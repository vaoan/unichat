# rust — notes for Claude

The Rust core and, later, the Slint window. The design, the order of the ports and how parity is proved are in
`docs/superpowers/specs/2026-12-29-rust-core-slint-window-design.md`. The Java core and the Java window stay, both
working, until the end.

- **`core/` (`unichat-core`).** It serves the window protocol (`docs/PROTOCOL.md`) on the loopback address at a port
  of its own, and says where on its first line of output. Its guard is the Java core's (`guard::ours`: Host, Origin).
  Whatever it hasn't ported it forwards, request for request, to the Java core given by `--forward-to`
  (`forward.rs`); only `Host` and `Origin` are renamed, and hop-by-hop headers are left out. It ends when its input
  ends, so it never outlives what started it.
- **`slint-window/` (`unichat-slint`).** Only a window, like the web one: it finds the core through
  `<data>/core-link.json` (counted only while the core holds `unichat.lock`: `lock.rs`, fcntl as Java's `tryLock`),
  speaks `/rpc` and `/events` (`wire.rs`: no proxy, no redirect, the contract's version read from `contract.json` by
  `build.rs`), follows `welcome`'s sign-in (signed out it draws only the core's welcome), draws the rail and the chat
  list (`drawing.rs`, `ui/app.slint`; a list drawn again is changed in place so the focus stays) and redraws on
  `chatList_onChanged` one ask at a time (`latest.rs`). Every word is `texts_text`'s (`texts.rs`). Every call is
  `wire.call("role", "method", …)` with both as text, so `WebUsageTest` writes `docs/protocol/uses-slint.txt` from them.
  - Tests, all headless (Slint's testing backend): `tests/drawing.rs` (every part drawn and pressed by a screen reader,
    the mouse and the keyboard), `tests/failures.rs` (a fake core that fails, refuses, signs in and out, or ends the
    events), and `tests/core.rs` against the real Java core with the demo, ignored by a plain `cargo test`:
    `SlintWindowTest` starts `--core` and runs them (`./mvnw test -Dtest=SlintWindowTest -Dunichat.slintWindow=true`,
    with cargo on the `PATH`; CI's `rust` job).
  - On Linux it builds against fontconfig (`libfontconfig-dev`).
  - Its id to the core is `slint` unless `--window <id>` names another: two started with the same id share one place,
    and the second's events end the first's (the core's rule for a reload), which then says the connection was lost.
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

## Lessons
- Each forwarded call opened its own connection to the Java core, and the over-the-wire suite ran the Mac out of ports ("Can't assign requested address", 209 errors). `Upstream` keeps a pooled client (`hyper_util` legacy `Client`); `calls_one_after_another_reuse_the_connection_to_the_java_core` counts them.
- Slint's generated code puts `#[allow(unsafe_code)]` on its own items, which the workspace's `forbid` refuses to compile: `slint-window` denies `unsafe_code` instead (its own `[lints]`), and `no_allow_of_unsafe_code_is_ours` keeps any allow or unsafe block out of our files.
- `ElementHandle` (finding what a screen reader hears) found nothing: it needs Slint's debug info, which `build.rs` turns on for debug builds only (`with_debug_info`).
- A `ListView` makes its rows only as it lays them out, and a look at the element tree alone doesn't lay it out: the first query after drawing missed every row. The tests call `mock_elapsed_time(Duration::ZERO)` before looking (`settle`).
- A `ListView` makes only the rows in sight, and Tab went round them: a row past the window's foot was never reached by the keyboard. The rows are a `ScrollView` of every row (`rows_past_the_windows_foot_are_reached_by_the_keyboard`).
- A property named `row` on a component inside a layout clashed with the grid's own `row` ("Cannot override property 'row'"): the row's data is `chat`.
- Every redraw put new models into the window, Slint made every row and button again, and the focus was lost after each choice (the reviewer). `drawing::sync` changes a model in place, row by row; `a_list_drawn_again_keeps_the_focus_where_it_was`.
