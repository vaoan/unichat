# model — notes for Claude

Domain data, no dependencies in the project: mutable `Chat`, `Message`; records `Member`, `Account`.

- `Network` maps each network to its bridge bot localpart / puppet prefix / protocol id: it must match `server/setup.*` and `src/main/resources/app/unichat/server/`. It is queried with `switch` in several places (known debt): a new network touches all of them, grep for `Network.`.
- `Message.revision()` decides whether a timeline row redraws: a new drawn field goes in there (`ui/timeline/CLAUDE.md`).
- Pure logic with tests: `StrangerText` (what breaks drawing, out of a message's text), `Markup` (WhatsApp/Discord marks → `formatted_body`, escaping before tags), `TextFormat`, `MimeTypes` (the one extension ↔ type table, both ways: `extension`, `ofFileName`, `of(Path)`; use it instead of another), `Mxc` (a media address, parsed and checked), `MediaLibrary`.

## Lessons
- A WhatsApp Business account (Animals Veterinaria, 2026-12-17) wrote its promotions with Windows line ends: `Message.preview` turned `\n` into spaces and left each `\r`, which a JavaFX `Label` draws as a line break, so the chat's row in the list grew three lines tall. A message's text (`setBody`, `setHtml`, `setHtmlText`, the one door every text comes through) goes through `StrangerText.clean`: every line end becomes `\n`, invisible controls and the marks that turn text around go, and a letter keeps at most 4 stacked marks, while accents, other scripts and emoji stay (`StrangerTextTest`, `MessageTest.windowsLineEndsBecomeOneLineEnd`). What a stranger writes is cleaned where it enters the model, never in each place that draws it.
