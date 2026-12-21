package app.unichat.api;

import java.time.Instant;

/** What learning changed last: {@code when}, and the traits it added and removed since (hand edits count too). */
public record LastLearned(Instant when, StyleDiff changes) {}

