package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WireMethodsTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A role of the test's own, so no other test has asked for its methods. */
    interface Counter {
        void add(String what);
        void add(Integer how);
        void reset(String why);
        int read();
    }

    private static JsonNode types(String... names) {
        return JSON.valueToTree(names);
    }

    @Test
    void aMethodsFormsAreReadByReflectionOnce() {
        long before = WireMethods.scans();
        Method first = WireMethods.find(Counter.class, "reset", 1, MissingNode.getInstance());
        for (int i = 0; i < 50; i++) assertEquals(first, WireMethods.find(Counter.class, "reset", 1, MissingNode.getInstance()));
        assertEquals(before + 1, WireMethods.scans(), "every call and event after the first reads none");
    }

    @Test
    void theTypesStillChooseAmongSeveralForms() throws NoSuchMethodException {
        long before = WireMethods.scans();
        assertEquals(Counter.class.getMethod("add", Integer.class), WireMethods.find(Counter.class, "add", 1, types("java.lang.Integer")));
        assertEquals(Counter.class.getMethod("add", String.class), WireMethods.find(Counter.class, "add", 1, types("java.lang.String")));
        assertThrows(IllegalArgumentException.class, () -> WireMethods.find(Counter.class, "add", 1, MissingNode.getInstance()),
                "two forms and no types: name them");
        assertEquals(before + 1, WireMethods.scans(), "one read for every form of it");
    }

    @Test
    void aNameThatIsNoneIsNeverKept() {
        long before = WireMethods.scans();
        assertThrows(IllegalArgumentException.class, () -> WireMethods.find(Counter.class, "madeUp", 0, MissingNode.getInstance()));
        assertThrows(IllegalArgumentException.class, () -> WireMethods.find(Counter.class, "madeUp", 0, MissingNode.getInstance()));
        assertEquals(before + 2, WireMethods.scans(), "what a caller makes up is read again, never kept");
    }
}
