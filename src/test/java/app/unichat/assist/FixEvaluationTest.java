package app.unichat.assist;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An evaluation note, kept as a fixture: messages written fast, in Spanish and English, with what a correct fix returns
 * (better writing in the same voice: accents, ¿¡, split words, capitals and the punctuation needed; the words,
 * emoji, "XD", slang such as "xq" or "tbh", the language mix and the length stay). {@code fixed} is for a person trying
 * the prompt by hand to compare with; no AI runs here, so the test checks the prompt's content: each one carries the
 * rules that lead to its fix, and never the learned style that told the AI to keep the mistakes.
 */
class FixEvaluationTest {
    /** A message as typed, what a correct fix gives back, and the rules of the prompt that make it so. */
    record Sample(String typed, String fixed, List<String> rules) {}

    static final List<Sample> SAMPLES = List.of(
            new Sample("si voy denuevo mañana xq no pude hoy XD", "Sí, voy de nuevo mañana xq no pude hoy XD",
                    List.of("\"denuevo\" is \"de nuevo\"", "accents", "\"XD\"", "slang")),
            new Sample("como estas? ya llegaste a la casa", "¿Cómo estás? ¿Ya llegaste a la casa?",
                    List.of("¿ ¡", "capital letter at the start of a sentence", "punctuation")),
            new Sample("ok dale nos vemos en el meeting a las 5 😅", "Ok, dale, nos vemos en el meeting a las 5 😅",
                    List.of("mixing languages", "emojis", "Never translate it")),
            new Sample("i dont think its gonna work tbh, lets try tmrw", "I don't think it's gonna work tbh, let's try tmrw",
                    List.of("spelling", "slang", "informal", "capital letter at the start of a sentence")),
            new Sample("las cosas que me dijistes ayer estaba bien", "Las cosas que me dijiste ayer estaban bien",
                    List.of("agreement", "spelling", "their words")));

    /** The learned style that made fixes worse: written from fast typing, it ordered the mistakes kept. */
    static final String FAST_TYPING_STYLE = "- Casual Spanish: accents/¿ often dropped, typos kept, fused words ('denuevo')\n- Ríe con XD";

    @Test
    void eachSampleGetsTheRulesThatLeadToItsFix() {
        for (Sample s : SAMPLES) {
            String p = FixPrompt.build(s.typed());
            assertTrue(p.contains("\n" + s.typed() + "\n"), "the text as it was typed: " + p);
            for (String rule : s.rules()) assertTrue(p.contains(rule), s.typed() + " needs «" + rule + "»: " + p);
        }
    }

    @Test
    void aStyleLearnedFromFastTypingNeverReachesAFixNorADraftAsAnOrder() {
        String draftStyle = StylePrompt.section(FAST_TYPING_STYLE);
        assertFalse(draftStyle.contains("typos kept"), draftStyle);
        assertTrue(draftStyle.contains("- Ríe con XD"), draftStyle);
        for (Sample s : SAMPLES) assertFalse(FixPrompt.build(s.typed()).contains("typos kept"));
    }
}
