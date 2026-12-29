# rust — notes for Claude

The Rust core and, later, the Slint window. The design, the order of the ports and how parity is proved are in
`docs/superpowers/specs/2026-12-29-rust-core-slint-window-design.md`. The Java core and the Java window stay, both
working, until the end.

- **`core/` (`unichat-core`).** It serves the window protocol (`docs/PROTOCOL.md`) on the loopback address at a port
  of its own, and says where on its first line of output. Its guard is the Java core's (`guard::ours`: Host, Origin).
  Whatever it hasn't ported it forwards, request for request, to the Java core given by `--forward-to`
  (`forward.rs`); only `Host` and `Origin` are renamed, and hop-by-hop headers are left out. It ends when its input
  ends, so it never outlives what started it.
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
