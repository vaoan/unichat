package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The contract's own subset of JSON Schema, checked keyword by keyword: a good value passes, a bad one says where and why. */
class ContractCheckTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DEFS = """
            {"Kind":{"enum":["A","B"]},
             "Round":{"type":"object","additionalProperties":false,"required":["r"],
                      "properties":{"@type":{"const":"x.Round"},"r":{"type":"integer"}}},
             "Square":{"type":"object","additionalProperties":false,"required":["s"],
                       "properties":{"@type":{"const":"x.Square"},"s":{"type":"integer"}}},
             "Shape":{"oneOf":[{"$ref":"#/$defs/Round"},{"$ref":"#/$defs/Square"}],"x-family":true}}""";

    private static List<String> check(String value, String schema) throws IOException {
        return ContractCheck.problems(JSON.readTree(value), JSON.readTree(schema), JSON.readTree(DEFS));
    }

    @Test
    void type() throws IOException {
        assertEquals(List.of(), check("\"x\"", "{\"type\":\"string\"}"));
        assertEquals(List.of("$: expected string, got number"), check("3", "{\"type\":\"string\"}"));
        assertEquals(List.of(), check("3", "{\"type\":\"integer\"}"));
        assertEquals(List.of("$: expected integer, got number"), check("3.5", "{\"type\":\"integer\"}"));
        assertEquals(List.of(), check("3", "{\"type\":\"number\"}"));
    }

    @Test
    void typeWithNull() throws IOException {
        assertEquals(List.of(), check("null", "{\"type\":[\"string\",\"null\"]}"));
        assertEquals(List.of(), check("\"x\"", "{\"type\":[\"string\",\"null\"]}"));
        assertEquals(List.of("$: expected string or null, got boolean"), check("true", "{\"type\":[\"string\",\"null\"]}"));
        assertEquals(List.of("$: expected string, got null"), check("null", "{\"type\":\"string\"}"));
    }

    @Test
    void propertiesRequiredAndClosed() throws IOException {
        String schema = "{\"type\":\"object\",\"additionalProperties\":false,\"required\":[\"a\"],"
                + "\"properties\":{\"a\":{\"type\":\"string\"},\"b\":{\"type\":[\"integer\",\"null\"]}}}";
        assertEquals(List.of(), check("{\"a\":\"x\",\"b\":null}", schema));
        assertEquals(List.of(), check("{\"a\":\"x\"}", schema));
        assertEquals(List.of("$.a: expected string, got number"), check("{\"a\":1}", schema));
        assertEquals(List.of("$.a: missing"), check("{}", schema));
        assertEquals(List.of("$.c: not in the contract"), check("{\"a\":\"x\",\"c\":1}", schema));
    }

    @Test
    void mapValues() throws IOException {
        String schema = "{\"type\":\"object\",\"additionalProperties\":{\"type\":\"integer\"}}";
        assertEquals(List.of(), check("{\"x\":1,\"y\":2}", schema));
        assertEquals(List.of("$.y: expected integer, got string"), check("{\"x\":1,\"y\":\"2\"}", schema));
    }

    @Test
    void enumAndConst() throws IOException {
        assertEquals(List.of(), check("\"A\"", "{\"$ref\":\"#/$defs/Kind\"}"));
        assertEquals(List.of("$: not one of [\"A\",\"B\"]"), check("\"C\"", "{\"$ref\":\"#/$defs/Kind\"}"));
        assertEquals(List.of(), check("\"k\"", "{\"const\":\"k\"}"));
        assertEquals(List.of("$: expected \"k\""), check("\"j\"", "{\"const\":\"k\"}"));
    }

    @Test
    void items() throws IOException {
        String schema = "{\"type\":\"array\",\"items\":{\"type\":\"integer\"}}";
        assertEquals(List.of(), check("[1,2]", schema));
        assertEquals(List.of("$[1]: expected integer, got string"), check("[1,\"2\"]", schema));
    }

    @Test
    void oneOfByItsKind() throws IOException {
        String schema = "{\"$ref\":\"#/$defs/Shape\"}";
        assertEquals(List.of(), check("{\"@type\":\"x.Square\",\"s\":2}", schema));
        assertEquals(List.of("$.s: expected integer, got string"), check("{\"@type\":\"x.Square\",\"s\":\"2\"}", schema));
        assertEquals(List.of("$: no kind named x.Triangle"), check("{\"@type\":\"x.Triangle\"}", schema));
        assertEquals(List.of("$: a kind of the family without @type"), check("{\"s\":2}", schema));
    }

    @Test
    void refAndAnyOf() throws IOException {
        String schema = "{\"anyOf\":[{\"$ref\":\"#/$defs/Round\"},{\"type\":\"null\"}]}";
        assertEquals(List.of(), check("null", schema));
        assertEquals(List.of(), check("{\"r\":1}", schema));
        assertFalse(check("{\"r\":\"1\"}", schema).isEmpty());
    }

    @Test
    void aCallbackOrARoleIsAnId() throws IOException {
        assertEquals(List.of(), check("{\"callback\":\"c1\"}", "{\"x-role\":\"Consumer\"}"));
        assertEquals(List.of(), check("{\"ref\":\"r1\"}", "{\"x-role\":\"Consumer\"}"));
        assertEquals(List.of("$: expected a callback or a role's ref"), check("{\"@type\":\"x.Recorder\"}", "{\"x-role\":\"Consumer\"}"));
    }

    @Test
    void anythingIsAnything() throws IOException {
        JsonNode any = JSON.readTree("{}");
        assertEquals(List.of(), ContractCheck.problems(JSON.readTree("[1,{\"a\":null}]"), any, JSON.readTree(DEFS)));
    }
}
