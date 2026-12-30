# Rust core and Slint window: design

## Intent

The person wants Unichat's core rewritten in Rust and its window in Slint. They want less RAM, faster code and faster
tests, and more of the work run in parallel. The Java core and the Java window stay, both working, until the end.
Then the same scenarios run on the Java window and on the Slint window, to check that they do the same thing.

## Goals

- **A Rust core** (`unichat-core`) that serves the protocol exactly as the Java core does (`docs/PROTOCOL.md`, the
  contract in `wire/contract.json`). Any window can then talk to either core without knowing which one it is.
- **A Slint window** (`unichat-slint`), only a window: it draws what the core gives and tells the core what the person
  did, the same way the Java and web windows do. It reaches full parity with the Java window.
- **Both kept working.** At every step, Java core + Java window is the product as it is today. Rust core + any window,
  and any core + Slint window, are ready only when the tests say so.
- **Windows and macOS**, as today.

## Non-goals

- No change to the protocol to suit Rust. A change a port needs goes through the contract's rules (a new minor or
  major, regenerated, both cores).
- tuwunel and the bridges stay as they are: native already.
- No phone app (memory: `no-phone-app`).

## Anti-goals

These would make it a failure even if it worked:
- The Java product breaking or getting slower while the port runs.
- A Rust core that "mostly" matches. Any answer that differs from the Java core's is a bug in the port.
- A Slint window that decides anything. As with every window, a rule it needs goes into the core, behind a role.
- Test runs that load the 8 GB Mac more than today. Rust tests run under the same `one-suite.sh` lock.

## Approaches considered

1. **Big bang: rewrite everything, then switch.** Nothing can be checked until the end, and the work takes months
   with two half-made Unichats. Rejected.
2. **Strangler core, chosen.** The Rust core serves the protocol from the first day. Every role it hasn't ported yet
   it forwards, request for request, to a Java core it starts itself as its child. Roles move to Rust one area at a
   time. Each moved role is proved by the existing over-the-wire suite: the Java window, with all its tests, talks to
   the Rust core. That suite is the parity check: a role is ported only when it passes against Rust. When nothing is
   forwarded any more, the Java core child is no longer started.
3. **Rust behind JNI inside the Java core.** This keeps the JVM's RAM, ties Rust to Java's object model, and gives no
   standalone core. Rejected.

The Slint window has only one sensible path: a new window speaking the protocol, like the web window. With approach
2 it works against the Java core from its first screen.

## Layout

```
rust/                  cargo workspace (Cargo.lock committed, pinned toolchain in rust-toolchain.toml)
  contract/            the contract's types and a client, generated from wire/contract.json at build time
  core/                unichat-core: the protocol's server, the proxy to the Java core, the ported roles
  slint-window/        unichat-slint: the window (ui/*.slint + Rust glue), a protocol client
```

- **Build:** `cargo` through `one-suite.sh` like Maven. Maven doesn't build Rust and Rust doesn't build Java; CI gets a
  `rust` job (fmt, clippy -D warnings, tests, on Linux, macOS and Windows).
- **Rules, as in Java:**
  - files under 800 lines, functions under 100 (clippy's `too_many_lines`);
  - no `unsafe` without a reason written beside it;
  - no `unwrap` outside tests;
  - one responsibility per module;
  - every fix gets a test watched failing first and a Lessons line in `rust/CLAUDE.md`.

## The core's ports, in order

Each step leaves every suite green.

0. **Foundations:** the workspace, CI, the contract's generated types, and the protocol's server with every role
   forwarded. Tested by the Java window's over-the-wire suite against the Rust core, all forwarded.
1. **Leaves first:** `texts`, `keys`, `look`, `preferences`, `commands`. Small, no network, many callers.
   Done as far as parity allows: Rust answers `texts.text`; the rest stays forwarded until the state it reads moves
   with its writers (`rust/CLAUDE.md`, "Shared state").
2. **The window's place and bars:** `window`, `bars`.
3. **Matrix and the session:** the Matrix client (sync, rooms, sending, media), `session`, `chat`, `messageBox`,
   `forwards`.
4. **Drawing models:** `chatList`, `timeline`, `newChat`, `loadOlder`.
5. **The rest:** `settings` (and the cloud, vault and backups behind it), `picks`, `saving`, `signIns`, `welcome`,
   `ai`, `writing`, `transcription`, `linkVideos`.
6. **The Java core child is no longer started.** The whole over-the-wire suite runs against Rust alone.

## The Slint window's steps

1. Connect (`core-link.json`, `/session`, `/events`, contract headers), the rail and the chat list.
2. The open chat (the timeline's rows and message tree, media through `/file`), the composer.
3. Menus, sheets, new chat, older chats, bars and toasts.
4. Settings (every `SettingsPages.Kind`), pickers (emoji, stickers, GIFs), the viewers.
5. Accessibility as the repo requires (keyboard, accessible texts, 160 % text, high contrast), and both languages
   through the core's texts.

## Proving parity

- **Core:** the over-the-wire suite run with the Rust core in place of the Java one, plus `ContractCheck`'s schema
  check on every answer.
- **Windows:** the scenarios of the Java window's UI tests, written once as steps (open the chat, type, send, open
  the menu…). Each step is run on the Java window and on the Slint window against the demo core
  (`MockChatService`). The comparison covers:
  - the calls each window made, held to the contract like `uses-java.txt` and `uses-web.txt`;
  - what each window shows, in the accessibility tree: texts, roles, focus.
  Headless only: Slint's testing backend, never the person's screen.

## What is left to the builder

- Crate choices, decided in the step that needs them: HTTP (hyper/axum), JSON (serde), async (tokio), Matrix
  (matrix-sdk or our own client, compared against how the Java client behaves).
- How code is generated from the contract: build.rs or a committed generator. Either way, `ContractTest`'s rule holds:
  generated files are committed and checked.
