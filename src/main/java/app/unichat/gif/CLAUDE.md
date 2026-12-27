# gif — notes for Claude

GIF search (`GifSearch` over `GifProviders`: `GiphyProvider`, `KlipyProvider`, each with the person's own key) and frame reading (`GifFrames`). Keys are `gif.<provider>.key`, kept on this machine (`Settings.staysOnThisMachine`). What a provider returns is a stranger's address: `GifFiles.download` takes https only, never this machine or its network (`support/PublicAddresses`, each redirect checked again, at most `MAX_HOPS`), stops past `MAX_BYTES` (20 MB) and reads the body under the same timeout as the headers (`support/BoundedBody`); a partial file is deleted. Tests reach a local http server through the package-private `fetch`, which skips the scheme and address checks.

## Lessons
- A page could make the core fetch any https address (the cloud's metadata, a router) through `sendGif` or `gifs.download`: `GifFiles.download` followed redirects with no address check. It checks each hop with `PublicAddresses.isPublic`, as `links/LinkInspector` does (`GifFilesTest.aGifOnThisMachineOrItsNetworkIsNeverFetched`).
