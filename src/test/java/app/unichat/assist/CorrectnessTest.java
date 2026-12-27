package app.unichat.assist;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What correct writing is, which a learned style never overrides, and what of a style is only voice. */
class CorrectnessTest {
    @Test
    void theRulesNameWhatIsAlwaysCorrectedAndWhatOfTheVoiceStays() {
        for (String rule : List.of("accents", "¿ ¡", "spelling", "\"denuevo\" is \"de nuevo\"", "punctuation", "agreement",
                "capital letter at the start of a sentence", "never their style"))
            assertTrue(Correctness.RULES.contains(rule), rule);
        for (String voice : List.of("their words", "slang", "tone", "informal", "emojis", "\"XD\"", "mixing languages", "short"))
            assertTrue(Correctness.RULES.contains(voice), voice);
        assertTrue(Correctness.RULES.contains("Their style never overrides this"), Correctness.RULES);
    }

    /** Bullets in English or Spanish that keep a mistake as a trait go; the rest, and the headings, stay as written. */
    @Test
    void onlyTheVoiceOfAStyleStays() {
        String style = """
                # Cómo escribe
                - Casual Spanish: accents/¿ often dropped, typos kept, fused words ('denuevo')
                - No usa ¿ ni ¡
                - Errores de tipeo frecuentes
                - Palabras pegadas: "osea", "aveces"
                - Misspells often; no capital letters
                * Sin mayúsculas al inicio
                - Laughs with "XD", mixes English
                - Usa «porfa», mensajes cortos
                - ALL CAPS when excited""";
        assertEquals("""
                # Cómo escribe
                - Laughs with "XD", mixes English
                - Usa «porfa», mensajes cortos
                - ALL CAPS when excited""", Correctness.voiceOnly(style));
        assertEquals("", Correctness.voiceOnly(null));
    }
}
