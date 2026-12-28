# codec — notes for Claude

Media codecs, moved out of `video` and `gif` (2026-12-20) so the window can draw with them without reaching the core
(docs/ARCHITECTURE.md, "The boundary"). Stateless: a file in, frames or a file out, with the bundled ffmpeg (`Ffmpeg`,
pinned by `support/PinnedTool`), libwebp (`AnimatedWebp`, `AnimDump`) and rlottie (`LottieStickers`). Uses only `support` and
`settings` (`ArchitectureTest.theMediaCodecsKnowOnlyTheUtilitiesAndSettings`). The lessons about these tools are still
in `video/CLAUDE.md` and `gif/CLAUDE.md`, where they were learned.

- `StickerPreviews` makes a favourite's very small preview (a GIF of at most 64 px and 12 frames when it moves, a PNG when not, never over 64 KB; one of two frames dropped until it fits) with the same decoders the window uses, after checking what the file declares (canvas, frames, bytes; `DECODES` counts what reached a decoder). `WebpLayout` (a WebP's headers, read before decoding) and `Scaled.fit` moved here from `ui/media/AnimatedImage` so both use one copy (`StickerPreviewsTest`).

## Lessons
- `GifFrames.read` made its canvas as big as the GIF's logical screen said, and each frame as big as its descriptor said, before anything was checked: 14 bytes from a stranger saying 20000x20000 behind an 8x8 frame took 1.6 GB and the test's JVM died (found writing the favourites' previews; the window's stickers and GIFs went through it too). Then the security review: 1000 frames of 1x1 on a 4096x4096 canvas passed every per-frame check and were 64 GB of drawing, and `ImageHeaders.size` gives a GIF's first frame, not its canvas. `GifFrames.declared` checks the canvas (`MAX_PIXELS`), that every frame lies inside it, and canvas × frames (`MAX_TOTAL_PIXELS`) before anything is made (`GifFramesTest`). A picture's first frame isn't its size, and per-frame caps aren't a total: check every size its headers declare, and their sum.
