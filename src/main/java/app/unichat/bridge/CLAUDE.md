# bridge — notes for Claude

What `matrix` and `server` share about the bridges, so neither depends on the other: `BridgeStates` (the account states bridges POST to `server/StatusEndpoint`) `BridgePorts` (each bridge's port, for direct media) and `LoginsCache` (the logins `matrix` keeps in `matrix.logins.<protocolId>`, which `server` reads to know which bridges have an account), `ChatLimits` (how many chats "Load older chats" asked each bridge for, `olderChats.*`), `BridgeDidntAnswer` (a bridge restarted with new limits that didn't come back) and `SessionFields` (which login values each cookie/token bridge keeps and which login step field each fills, for a second computer: `server/BridgeSessions` reads with it, `matrix` submits with it; the table is in `server/CLAUDE.md`, "Shared sessions").

## SessionFields
- Values are live secrets: never in a log, an exception message or a `toString` (`support/SharedSession` prints field names only).
- `valid` is the gate before anything is submitted: a field of that bridge only, one line, no control or Unicode line-break characters, at most 8 KiB, a single cookie/token (no `;`, no space) except LinkedIn's three headers, and Discord's token shape (`support/DiscordTokens`, the one pattern `login/DiscordToken` reads too). `fromMetadata`/`fromLegacyDiscordToken` map nothing when one value fails it.
- Messenger's logins carry `SessionFields.FLOW` = `messenger` beside their cookies (messenger.com's cookies need Messenger's flow); it is not a step field: submit only the step's own field ids. `flow(bridge, fields)` gives the flow a session goes through.
- `followUp` marks the step after the values: X's Chat PIN is typed by the person (never stored); Meta's history PIN is submitted empty.
- LinkedIn's jar is Go's `[]*http.Cookie` as JSON: `Name`, `Value`, `Quoted` (capitalised); a quoted value goes back in quotes.
