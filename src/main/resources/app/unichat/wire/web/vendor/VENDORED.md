# Vendored modules

The web window's only third-party code: plain ES modules, no build, no npm. Each file is exactly the one published at
its URL; `VendoredFilesTest` fails the build when a file here differs from its SHA-256 below, or isn't listed.
To update one: download it, read it, replace it, and change its line here (version, URL, hash).

| File | Version | Source | License | SHA-256 |
|---|---|---|---|---|
| preact.module.js | 10.25.4 | https://unpkg.com/preact@10.25.4/dist/preact.module.js | MIT | 1a1af6db5b7549506c0247211860a322db7145cd254cd7f1781daf3ece7a54ab |
| htm.module.js | 3.1.1 | https://unpkg.com/htm@3.1.1/dist/htm.module.js | Apache-2.0 | ab33dd3f38059b9be4d5f5350128eefb2356639c4e0bbe9d9e8b3ba75847e9e4 |
