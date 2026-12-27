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

    /** Voice traits that only name a capital, an accent or a sign stay (review: they were dropped). */
    @Test
    void voiceThatNamesCapitalsAccentsOrSignsStays() {
        for (String voice : List.of("- Usa MAYÚSCULAS para enfatizar", "- Capitalizes whole words for emphasis",
                "- Saluda con «¡Epa!» y nunca usa «usted»", "- Responde con «¡Dale!» casi nunca formal",
                "- Pone el emoji pegado a la palabra", "- Imita el acento paisa", "- Uses British spelling (colour)",
                "- Uses informal grammar: gonna, wanna", "- Admits mistakes with 'my bad'", "- No final period on short messages",
                "- Nunca dice «¡hola!» sino «¡epa!»", "- Sin rodeos: «¿vamos o no?»", "- Dice «sin problema ¡tranqui!»",
                "- Rarely says no to plans; uses «¡dale!»", "- Oh, never formal",
                "- Nunca usa mayúsculas para gritar", "- Never uses capital letters for emphasis",
                "- Nunca escribe en mayúsculas sostenidas", "- Sin signos de exclamación: tono calmado",
                "- Never uses punctuation for drama", "- Never punctuation-heavy, just emoji",
                "- Prefers no punctuation at the end of short messages", "- Nunca grita en MAYÚSCULAS",
                "- Nunca escribe todo en mayúsculas", "- Never shouts in capital letters", "- No abusa de las mayúsculas"))
            assertEquals(voice, Correctness.voiceOnly(voice), voice);
    }

    /** Mistakes kept as traits, however they are worded (review: these got through). */
    @Test
    void mistakesWordedAnyWayGo() {
        for (String mistake : List.of("- Junta palabras: osea, aveces", "- No separa palabras (denuevo, osea)",
                "- No usa signos de apertura", "- Sin signos de apertura ni cierre", "- No pone signos de interrogación al inicio",
                "- Rara vez usa el signo de apertura", "- Skips apostrophes: dont, im, cant", "- Drops apostrophes",
                "- Escribe sin puntos ni comas", "- Nunca usa tildes", "- Tildes omitidas", "- Rarely uses accents",
                "- No abre los signos de pregunta", "- Empieza las frases sin mayúscula", "- Sin mayúscula inicial", "- No acentúa",
                "- Escribe sin acentuar", "- Omite la h", "- Confunde b y v",
                "- Sin mayúsculas", "- No usa mayúsculas", "- Never capitalizes the first word", "- Doesn't capitalize sentences",
                "- Writes i instead of I", "- Rarely uses capital letters except names", "- Sin puntuación", "- No punctuation at all",
                "- Escribe sin signos de puntuación", "- Sin mayúsculas ni puntos", "- No usa mayúsculas ni signos",
                "- Sin puntuación salvo emojis", "- Never uses punctuation except emoji", "- No uses capitals",
                "- No usa mayúsculas en nombres propios", "- Rarely uses capitals for names", "- Sin mayúsculas en los nombres"))
            assertEquals("", Correctness.voiceOnly(mistake), mistake);
    }

    /** A hand-edited file isn't always bullets: numbered lines and prose are judged the same; headings stay. */
    @Test
    void numberedLinesAndProseAreJudgedToo() {
        assertEquals("# Estilo\n1. Ríe con XD\nEscribe corto.", Correctness.voiceOnly("""
                # Estilo
                1. Ríe con XD
                2. Typos kept
                Escribe corto.
                Omite las tildes casi siempre."""));
    }

    /** A hand-edited file can be any length: a long run of signs is read in linear time (review: it took 15 s). */
    @Test
    void aLongRunOfSignsIsReadInLinearTime() {
        for (String line : List.of("¡".repeat(20_000), "- " + "¡ ".repeat(10_000), "- no " + "a ".repeat(10_000))) {
            app.unichat.CountedReads read = new app.unichat.CountedReads(line);
            Correctness.keepsAMistake(read);
            assertTrue(read.perChar() < 200, "a few dozen chars read per char, not the whole line: " + read.perChar());
        }
    }
}
