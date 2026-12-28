# codec — notes for Claude

Media codecs, moved out of `video` and `gif` (2026-12-20) so the window can draw with them without reaching the core
(docs/ARCHITECTURE.md, "The boundary"). Stateless: a file in, frames or a file out, with the bundled ffmpeg (`Ffmpeg`,
pinned by `support/PinnedTool`), libwebp (`AnimatedWebp`, `AnimDump`) and rlottie (`LottieStickers`). Uses only `support` and
`settings` (`ArchitectureTest.theMediaCodecsKnowOnlyTheUtilitiesAndSettings`). The lessons about these tools are still
in `video/CLAUDE.md` and `gif/CLAUDE.md`, where they were learned.
