# app.unichat.service.pages — the settings pages, notes for Claude

The pages of Ajustes as the core draws them for any window (`api/SettingsPages`, served by `service/WindowSettings`). A window only draws what a page says and sends what an item offers; every rule is here.

- A page is a `PageMaker` (its id, its title's key, whether the list shows it) drawing a `Drawn` with a `Form`: groups of items, each with what applies it. `Form` checks a value by the item's kind (a toggle "true"/"false", a choice one of its options, a slider within its range and rounded to its step, text no longer than `FIELD_MAX`/`AREA_MAX`); `Drawn` refuses an item no longer on the page or disabled (`settings.gone`) and a value the item doesn't take (`settings.refused`). Every `set` and `press` draws the page again first, so it acts on what is true now.
- `Book.standard()` is the list in the Java window's order; a page not moved yet is `Pending` (an empty page). `addAccount` is shown as the first page until signing in moves (phase 7).
- A step (a code on screen, a confirmation, a folder being chosen) is a `Step` kept per window in `Steps`: showing another page ends it, `back` leaves it, and `wipe` empties what it held (a secret, a code).
- A row that only matters to the desktop window (close to the tray, the Dock) says so (`Form.desktopOnly`, `settings.desktopOnly`) and is still set from any window.
- What a page does outside the preferences runs here, in the core (`Speech.say` for "Test the voice", `I18n.use` for a language): a window never does it.
- Tests draw a page with `Contexts.plain()` and a `MemoryPreferences`.
