package app.unichat.assist;

import app.unichat.api.StyleCorrection;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StylePromptTest {
    @Test
    void theLearningPromptCarriesTheFileMyMessagesAndCorrectionsAndItsLimits() {
        String p = StylePrompt.learn("- Ríe con hahaha", List.of("hahaha sí", "nos vemos"),
                List.of(new StyleCorrection("jajaja qué chido", "hahaha qué bien")), Locale.forLanguageTag("es"));
        assertTrue(p.contains("- Ríe con hahaha"));
        assertTrue(p.contains("hahaha sí") && p.contains("nos vemos"));
        assertTrue(p.indexOf("jajaja qué chido") < p.indexOf("hahaha qué bien"));
        assertTrue(p.contains("40"), "the bullet cap");
        assertTrue(p.contains("no names"), "no one else's data");
    }

    @Test
    void aCorrectionShowsWhatItAnsweredThenTheDraftThenWhatWasSent() {
        String p = StylePrompt.learn("", List.of(), List.of(
                new StyleCorrection("Claro, nos vemos a las 5", "va, a las 5", "¿nos vemos hoy?\n¿a qué hora?"),
                new StyleCorrection("jajaja", "hahaha")), Locale.forLanguageTag("es"));
        assertTrue(p.contains("- «¿nos vemos hoy? ¿a qué hora?» → «Claro, nos vemos a las 5» → «va, a las 5»"), p);
        assertTrue(p.contains("- «jajaja» → «hahaha»"), "an old one, with no context: " + p);
        assertTrue(p.contains("tell style from content"), "what the context is for");
    }

    @Test
    void aReplyTooLongOrEmptyIsRefused() {
        assertNull(file("  "));
        assertNull(file("x".repeat(3001)));
        assertEquals("- corto", file("```\n- corto\n```"));
    }

    @Test
    void onlyAListOfAtMost40BulletsIsAStyleFile() {
        assertNull(file("No tengo suficiente información para actualizar el archivo."));
        assertNull(file("- uno\nY aquí una explicación"));
        assertNull(file("- x\n".repeat(41)));
        assertEquals("# Estilo\n- uno\n\n* dos", file("# Estilo\n- uno\n\n* dos"));
    }

    @Test
    void anEmptyStyleAddsNothingToAPrompt() {
        assertEquals("", StylePrompt.section(" "));
        assertTrue(StylePrompt.section("- hahaha").contains("- hahaha"));
    }

    @Test
    void theLearningPromptGivesTheLimitAndWhatTheFileAlreadyTakes() {
        String p = StylePrompt.learn("- uno\n- dos", List.of("hola"), List.of(), Locale.forLanguageTag("es"));
        assertTrue(p.contains("3000 characters"), p);
        assertTrue(p.contains("already has " + "- uno\n- dos".length()), "how much room is left: " + p);
    }

    @Test
    void whyAnAnswerIsRejectedIsSaidOnce() {
        assertEquals(StylePrompt.Problem.TOO_LONG, StylePrompt.check("- a\n".repeat(1000)).problem());
        assertEquals(StylePrompt.Problem.PROSE, StylePrompt.check("Aquí está tu archivo:\n- a").problem());
        assertEquals(StylePrompt.Problem.PROSE, StylePrompt.check("x".repeat(3001)).problem(), "prose first: not worth shortening");
        assertEquals(StylePrompt.Problem.TOO_MANY_BULLETS, StylePrompt.check("- a\n".repeat(41)).problem());
        assertEquals(StylePrompt.Problem.NO_ANSWER, StylePrompt.check(null).problem());
        assertEquals(new StylePrompt.Verdict("- hahaha", null), StylePrompt.check("- hahaha"));
    }

    private static @Nullable String file(String reply) {
        return StylePrompt.check(reply).file();
    }

    /** The notes are the person's to read in Ajustes: in their language, though the instructions are English. */
    @Test
    void theStyleNotesAreWrittenInThePersonsLanguage() {
        String es = StylePrompt.learn("- Ríe con jajaja", List.of("jajaja sí"), List.of(), Locale.forLanguageTag("es"));
        assertTrue(es.contains("Write the file in Spanish, this person's language, whatever language their messages are in "
                + "(which languages they write in is one of the traits)"), es);
        assertFalse(es.contains("write it in that one"), "their messages never switch the file's language");
        String en = StylePrompt.learn("", List.of("lol yes"), List.of(), Locale.ENGLISH);
        assertTrue(en.contains("Write the file in English"), en);
        assertTrue(es.contains("- Ríe con jajaja\n") && es.contains("- jajaja sí\n"), "their own file and messages, as they are");
        String shorter = StylePrompt.shorten("- Ríe con jajaja");
        assertTrue(shorter.contains("in the same language it's written in (don't translate it)"), "shortening keeps its language: " + shorter);
        assertTrue(shorter.contains("above all keep what comes from their corrections"), shorter);
    }

    /** Fast typing isn't a style: the learner is told never to keep typos, dropped accents or fused words as traits. */
    @Test
    void theLearnerNeverRecordsMistakesAsStyle() {
        String p = StylePrompt.learn("- Casual Spanish: accents/¿ often dropped, typos kept", List.of("si voy denuevo"), List.of(),
                Locale.forLanguageTag("es"));
        assertTrue(p.contains("- Never record their mistakes as style: typos, misspellings, missing accents or opening question and "
                + "exclamation marks, words run together or split wrongly, a missing capital letter at the start of a sentence or punctuation "
                + "the sentence needs. That is fast typing, not how they want to write"), p);
        assertTrue(p.contains("remove any bullet of the current file that keeps a mistake as a trait"), p);
        assertFalse(p.contains("punctuation, capitalization,"), "only punctuation and capitals that are voice: " + p);
    }

    /** A style that already keeps mistakes reaches a draft without them, in either language the file is written in. */
    @Test
    void aStyleThatKeepsMistakesReachesADraftWithoutThem() {
        String s = StylePrompt.section("""
                # Estilo
                - Casual Spanish: accents/¿ often dropped, typos kept, fused words ('denuevo')
                - Omite las tildes y los signos de apertura
                - Escribe todo en minúsculas
                - Ríe con «XD» y mezcla inglés
                - Laughs with "lol", lowercase starts
                - Mensajes cortos""");
        assertTrue(s.contains("- Ríe con «XD» y mezcla inglés\n- Mensajes cortos"), s);
        for (String gone : List.of("typos kept", "tildes", "minúsculas", "lowercase")) assertFalse(s.contains(gone), gone + ": " + s);
        assertTrue(s.contains(Correctness.RULES), "and the style never overrides correct writing: " + s);
        assertEquals("", StylePrompt.section("- typos kept\n- sin tildes"), "nothing left: no section");
    }

    /** Corrected drafts are examples of their voice, not of their typing. */
    @Test
    void examplesTeachTheVoiceNotTheTypos() {
        String s = StylePrompt.examplesSection(List.of(new StyleCorrection("Sí, de nuevo", "si denuevo")));
        assertTrue(s.contains("learn their voice from them, never their typing mistakes"), s);
    }
}
