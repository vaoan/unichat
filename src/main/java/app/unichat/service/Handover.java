package app.unichat.service;

import app.unichat.api.Computer;
import app.unichat.support.HandoffBox;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the core hands the sign-ins so a computer of the person's without Telegram is let in by one with it
 * ({@link SignsInShared#handOver}): the vault's asks, the other computers as their files say, and whom to tell.
 *
 * @param box      where the computers ask each other in, sealed in the vault
 * @param others   the person's other computers as the last open round read them
 * @param ended    an ask of this computer's that ended so the person hears of it: signed in, or Telegram's password asked
 * @param tell     what this computer's letting in tells the person, in their words (a toast and a desktop notice): whom it
 *                 let in, or that it lets in no more today
 */
public record Handover(HandoffBox box, Supplier<List<Computer>> others, Consumer<SignInOutcome> ended, Consumer<String> tell) {}
