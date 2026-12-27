package app.unichat.assist;

import app.unichat.api.AiPreferences;
import app.unichat.api.Assistant;
import app.unichat.api.FixMode;
import app.unichat.api.StyleCorrection;
import app.unichat.model.Message;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window's AI is this package's: the same prompts, the same choices. */
class AssistanceTest {
    private final Assistant ai = new Assistance();

    @AfterEach
    void back() {
        for (String k : new String[] {"ai.engine", "ai.fixMode", "ai.instructions"}) Settings.get().clear(k);
    }

    @Test
    void thePromptsAreThePackagesOwnWithThePersonsInstructions() {
        AiSettings.setInstructions("Sé breve.");
        Message m = new Message("m", "c", "s", "Ana", false, Instant.EPOCH);
        m.setBody("¿Vienes mañana?");
        List<StyleCorrection> examples = List.of(new StyleCorrection("Sí", "Sí, claro"));
        assertEquals(unfenced(ReplyPrompt.build("Sé breve.", AiSettings.folder() != null, List.of(m), null, "sí", Map.of(), "", examples)),
                unfenced(ai.replyPrompt(List.of(m), null, "sí", Map.of(), "", examples)));
        assertEquals(unfenced(FixPrompt.build("hola")), unfenced(ai.fixPrompt("hola")));
        Message mine = new Message("e", "c", "s", "Yo", true, Instant.EPOCH);
        mine.setBody("si voy");
        assertEquals(unfenced(EditPrompt.build("Sé breve.", AiSettings.folder() != null, List.of(m, mine), mine, "sí voy", Map.of(), "",
                examples)), unfenced(ai.editPrompt(List.of(m, mine), mine, "sí voy", Map.of(), "", examples)));
        assertEquals(FixPrompt.keepWrapping("> a\\nb", "B"), ai.keepWrapping("> a\\nb", "B"));
        assertEquals(FixPrompt.addsWhatWasntThere("hola", "hola y adiós"), ai.addsWhatWasntThere("hola", "hola y adiós"));
        assertTrue(ai.hasGaps("nos vemos [...]"));
        assertArrayEquals(ReplyPrompt.firstGap("a [...] b"), ai.firstGap("a [...] b"));
        assertEquals(List.of(), ai.voiceNotesToHear(List.of(m), null));
    }

    /** Each prompt fences what strangers wrote with marks of its own, never guessed: the same prompt but for them. */
    private static String unfenced(String prompt) {
        return prompt.replaceAll("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", "FENCE");
    }

    @Test
    void eachDraftTrackerIsNew() {
        assertNotSame(ai.drafts(), ai.drafts());
        var d = ai.drafts();
        d.drafted("c", "Nos vemos mañana a las cinco");
        var c = d.corrected("c", "Nos vemos mañana a las seis", List.of());
        assertEquals("Nos vemos mañana a las seis", c == null ? null : c.sent());
    }

    @Test
    void theChoicesAreTheSettings() {
        AiPreferences p = AiSettings.ROLE;
        p.setProgram("CODEX");
        assertEquals(AiEngine.CODEX, AiSettings.engine());
        assertEquals("Codex", p.programLabel(p.program()));
        assertEquals(List.of("CLAUDE", "CODEX"), p.programs());
        p.setFixMode(FixMode.AFTER);
        assertEquals(FixMode.AFTER, AiSettings.fixMode());
        assertEquals(AiSettings.instructions(), p.instructions());
    }
}
