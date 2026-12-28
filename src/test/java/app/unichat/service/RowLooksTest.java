package app.unichat.service;

import app.unichat.api.Timeline.Look;
import app.unichat.api.Timeline.Quoted;
import app.unichat.api.Timeline.Reply;
import app.unichat.model.Message;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What's drawn around a message is the core's: whose name and picture show, the quote, "edited", the time, the buttons (tests run in Spanish). */
class RowLooksTest {
    private static final Instant AT = Instant.parse("2026-10-20T10:05:00Z");

    private static Message from(String sender, boolean mine) {
        Message m = new Message("$" + sender, "!c", sender, "Ana", mine, AT);
        m.setBody("hola");
        return m;
    }

    @Test
    void internalNamesInWordsAndTheRestAsWritten() {
        assertEquals("Revisar y pagar", RowLooks.buttonLabel("review_and_pay"));
        assertEquals("Ver pedido", RowLooks.buttonLabel("review_order"));
        assertEquals("Abrir enlace", RowLooks.buttonLabel("cta_url"));
        assertEquals("Galaxy message", RowLooks.buttonLabel("galaxy_message"), "an unknown name, still in words");
        assertEquals("Quiero el descuento", RowLooks.buttonLabel("Quiero el descuento"));
        assertEquals("OK", RowLooks.buttonLabel("OK"));
    }

    @Test
    void aMessagesButtonsComeInWordsAndADeletedOneHasNone() {
        Message m = from("@shop", false);
        m.setButtons(List.of("review_and_pay", "Quiero el descuento"));
        assertEquals(List.of("Revisar y pagar", "Quiero el descuento"), RowLooks.of(m, true, true, false, null, ZoneOffset.UTC).buttons());
        m.setDeleted(true);
        assertTrue(RowLooks.of(m, true, true, false, null, ZoneOffset.UTC).buttons().isEmpty(), "deleted: nothing to press");
    }

    @Test
    void othersInAGroupSayWhoseAtTheTopAndShowTheirPictureAtTheBottom() {
        Message theirs = from("@ana", false);
        Look top = RowLooks.of(theirs, true, false, true, null, ZoneOffset.UTC);
        assertTrue(top.showSender() && top.avatarColumn() && !top.avatar(), "the name over the group's first, a column kept");
        Look bottom = RowLooks.of(theirs, false, true, true, null, ZoneOffset.UTC);
        assertTrue(!bottom.showSender() && bottom.avatarColumn() && bottom.avatar(), "the picture beside the group's last");
        Look mine = RowLooks.of(from("@me", true), true, true, true, null, ZoneOffset.UTC);
        assertFalse(mine.showSender() || mine.avatarColumn() || mine.avatar(), "one's own say nothing of whose");
        Look two = RowLooks.of(theirs, true, true, false, null, ZoneOffset.UTC);
        assertFalse(two.showSender() || two.avatarColumn(), "a chat of two: nobody else to tell apart");
        assertEquals(Formats.nameColor("@ana"), top.senderColor(), "the one palette every window has for a name");
    }

    @Test
    void editedAndTheTimeAreSaid() {
        Message m = from("@ana", false);
        assertEquals("", RowLooks.of(m, true, true, false, null, ZoneOffset.UTC).edited());
        m.setEdited(true);
        Look edited = RowLooks.of(m, true, true, false, null, ZoneOffset.UTC);
        assertEquals(I18n.t("message.edited"), edited.edited());
        assertEquals(Formats.time(AT, ZoneOffset.UTC), edited.time());
        m.setDeleted(true);
        assertEquals("", RowLooks.of(m, true, true, false, null, ZoneOffset.UTC).edited(), "a deleted one isn't edited any more");
    }

    @Test
    void aQuoteSaysWhoAndWhatOrWhyNot() {
        Message mine = from("@me", true);
        Reply loaded = RowLooks.reply("$me", new ThreadRows.Far(Quoted.LOADED, mine));
        assertEquals(new Reply("$me", Quoted.LOADED, I18n.t("common.you"), "hola",
                I18n.t("a11y.replyingTo", I18n.t("a11y.toYou"))), loaded);
        Reply fetched = RowLooks.reply("$ana", new ThreadRows.Far(Quoted.FETCHED, from("@ana", false)));
        assertEquals("Ana", fetched.who());
        Reply coming = RowLooks.reply("$x", ThreadRows.Far.LOADING);
        assertEquals(new Reply("$x", Quoted.LOADING, I18n.t("message.original"), I18n.t("message.loadingOriginal"), ""), coming);
        assertEquals(I18n.t("message.notLoaded"), RowLooks.reply("$x", ThreadRows.Far.NOT_LOADED).text());
    }
}
