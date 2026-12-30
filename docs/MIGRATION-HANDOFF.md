# Handoff: resuming the Rust core and Slint window migration on another computer

Written 2026-12-30, when the work stopped on the 8 GB Mac so it could continue on a more powerful computer.
The design is in `docs/superpowers/specs/2026-12-29-rust-core-slint-window-design.md`; this page says where things
stand and how to pick them up.

## Starting the agent on the new computer

Open Claude Code in the clone and paste this, as it is:

> Read `docs/MIGRATION-HANDOFF.md` and resume the Rust core and Slint window migration as it says, without asking:
> first set up this computer and check it builds, then finish and merge `slint/window-1` and `rust/leaves`, then keep
> going through the design's steps in order, with parallel agents on disjoint areas. Every step goes through the full
> runs and a fresh review before it's merged and pushed to main, and CI on main must stay green. Answer me in Spanish
> and tell me after each merge what moved and what's next. Stop only for what's mine to decide.

**If you are that agent:** this page, the design, `rust/CLAUDE.md` and the root `CLAUDE.md` hold everything you need.
Work through these steps in order:
1. Set up and check the build, as "Setting up the new computer" says. If something is missing, install it if it's a
   developer tool; otherwise say what is missing.
2. Take each in-progress branch from the table below to its merge.
3. Continue through "Next" and then the design's steps. Keep this page's "Where things stand" up to date in the same
   change as each merge.

Use the person's choices in "How the person works". Ask only about what changes what gets built and that no rule here
settles.

## Where things stand

**On `main` (pushed; CI green on build, codeql and the rust job, on Linux, macOS and Windows):**
- Unichat 1.5.0 is released (tag `v1.5.0`): tuwunel v2.1.1, natives-8, CI green, 0 CodeQL alerts.
- Phase 0 of the migration:
  - `rust/` is a cargo workspace (`rust-toolchain.toml` pins 1.95.0). `rust/core` (`unichat-core --forward-to <java
    core>`) serves the protocol, guards Host and Origin as `WireServer` does, and forwards every request to the Java
    core over pooled connections.
  - With `-Dunichat.rustCore=<binary>`, the over-the-wire suite speaks through it: 4529 tests passed that way.
  - CI's `rust` job runs fmt, clippy `-D warnings` and the tests on three systems; the release waits for it.
- The flaky tests are fixed (TrayTest, UploadQueueTest, MessageFixUiTest, DevTools connect).

**Work in progress (pushed branches, not merged; their final full runs were not done):**

| Branch | What it has | What is left |
|---|---|---|
| `slint/window-1` | The Slint window, step 1 (`rust/slint-window`, binary `unichat-slint`). It finds the core by `core-link.json`, follows sign-in and sign-out, and draws the rail and the chat list, redrawn on `chatList_onChanged` one ask at a time. It sends `chatList_choose` and `chatList_open`, and every text comes from `texts_text`. Headless tests run on Slint's testing backend, against a fake core and against the real Java core (`SlintWindowTest`). `docs/protocol/uses-slint.txt` is held to the contract. A reviewer's findings are fixed (commit 9b638147). | 1. Merge main. 2. Run the full runs (below). 3. Measure the window's RAM against the demo core and report it. 4. Get a fresh review of the last commit, then fix and merge. |
| `rust/leaves` | `rust/contract`, generated from `contract.json` and checked. The Rust core answers `texts.text` itself, from the Java core's own bundles, in the language the Java core uses now, asked per call. `--tally` records what was answered, forwarded and asked, and `RustCore.close` fails a test when a ported method reached Java. `RustTextsParityTest` compares every key in both languages, byte for byte. The shared-state design (one owner, the writer's side, read per call, no copies) is in `rust/CLAUDE.md`, with why `keys`, `look`, `preferences`, `commands` and `texts.language` stay forwarded for now. Review findings are fixed (4ef75dfc). | The same four steps: merge main, run the full runs, get a fresh review, then fix and merge. |

Merge order: either first, then merge main into the other and rerun. Both touch `rust/Cargo.toml` (workspace
members), `rust/CLAUDE.md` and `WorkflowRulesTest`; the conflicts are additive.

**Next, after those two** (the design's order):
- **Core:** step 2, `window` and `bars`, then step 3, Matrix and the session, and so on. For any port of a role whose
  state the Java core also reads, follow the shared-state design in `rust/CLAUDE.md`.
- **Window:** step 2, the open chat (timeline rows, the message tree, media through `/file`) and the composer.
- **Also planned:** run the long suites on GitHub Actions in parallel shards. They take 25–45 min each on the Mac;
  they would take about 10–15 min there, and several branches could test at once.

## Setting up the new computer

1. `git clone https://github.com/vaoan/unichat.git`.
2. JDK 25 (Temurin). Export `JAVA_HOME` to it; JavaFX 27 needs 25.
3. Rust through rustup. `rust-toolchain.toml` installs 1.95.0 with clippy and rustfmt on the first `cargo` run in
   `rust/`.
4. For the tests that otherwise skip: `ffmpeg`, `webp` (img2webp, anim_dump) and Chrome or Chromium (the web window's
   tests).
5. GitHub token: a `secrets.txt` with a `GH_TOKEN=…` line, in a folder above the clone (the global rule: look in the
   repo, then its parents, then home). It is used directly, never through `gh auth login`, and never printed or
   written anywhere.
6. Check that everything builds before changing anything:
   - `./mvnw verify`;
   - in `rust/`: `cargo test`, `cargo clippy --all-targets -- -D warnings` and `cargo fmt --check`.

The person's Unichat data (accounts, chats, the tuwunel database) stays on the Mac; this page doesn't move it. Moving
it is the "second computer" feature (`docs/superpowers/specs/2026-12-01-second-computer-design.md`).

## The full runs a branch needs before merging

All four must pass: 0 failures and 0 errors, BUILD SUCCESS, and a log where
`grep -E "native thread|Corrupted channel|goodbye"` finds nothing. The class count ("Running app") must be at least
main's: 722 when this was written.

1. `./mvnw clean verify`: CI's `test` job. Its JaCoCo floors are checked only here.
2. `./mvnw clean verify -Pheadless-ui`.
3. `./mvnw test -Pover-the-wire`.
4. In `rust/`: `cargo build --release`, then
   `./mvnw test -Pover-the-wire -Dunichat.rustCore=$PWD/rust/target/release/unichat-core`, plus the cargo checks
   above.

Never merge after only one static checker has run. The whole `verify`, or `spotbugs:check pmd:check` together, is
the minimum.

## Running agents in parallel

Each agent works on its own branch in its own git worktree, in an area disjoint from the others. It commits there and
never merges or pushes to main; the lead reviews, runs the full runs and merges. Shared files (`rust/Cargo.toml`, the
role registries, `docs/PROTOCOL.md`, `.claude/lessons.tsv`, the folders' `CLAUDE.md`) only get small, additive edits.
When main moves, the branch merges main in. It never rebases.

Every agent finishes the same way:
1. Run the full runs.
2. Get a fresh `reviewer` subagent's review, plus `security-reviewer` if the change touches messages, media, files,
   URLs, processes or CI.
3. Fix every finding, whatever its severity, each with a test watched failing first.
4. Run the full runs again.
5. Report.

**Machine limits.** On the Mac every Maven and cargo run went through a lock, one at a time, with a time cap. On a
machine with 32 GB or more, three or four full runs can go at once. Keep a time cap on each run, so a hung test can't
block the others, and keep each worktree's `target/` its own.

## How the person works (keep these)

- They write in Spanish: answer in Spanish. Everything in the repo is in English.
- "Do it all without asking, with tests": they don't want questions about what has a sensible default.
- Installing on their computer is approved once the work passes; tell them when it's done.
- Every review finding is fixed, whatever its severity.
- Every fix gets a test watched failing first, plus a Lessons line in the area's notes.
- Headless only: nothing ever runs on their screen.
- RAM matters most. The Java core and the Java window stay working until the Slint window is proved to behave the
  same.
- The bridges stay the mautrix programs (Go). Only the Java code that manages them moves to Rust. tuwunel is already
  Rust.
