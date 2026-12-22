package io.jmjlabs.jq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jmjlabs.jq.demo.DemoEngine;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class JqEvaluatorTest {

    private static final String FIXTURE = "{"
            + "\"team\": \"jmjlabs\","
            + "\"users\": ["
            + "  {\"name\": \"jinto\", \"active\": true, \"score\": 95, \"tags\": [\"java\", \"go\"]},"
            + "  {\"name\": \"maya\", \"active\": false, \"score\": 72, \"tags\": [\"rust\"]},"
            + "  {\"name\": \"arjun\", \"active\": true, \"score\": 88, \"tags\": [\"go\", \"ts\"]}"
            + "]"
            + "}";

    private static List<String> runCompact(String query, String json) {
        FilterExpr expr = FilterParser.compile(query);
        JsonNode root = JsonParser.parse(json);
        return JqEvaluator.evaluate(expr, root).stream()
                .map(n -> JqEvaluator.formatOutput(n, false, true))
                .collect(Collectors.toList());
    }

    @Test
    void evaluatesPipesSelectObjectConstructionAndAggregations() {
        List<String> active = runCompact(
                ".users[] | select(.active and .score >= 90) | {user: .name, top_tag: .tags[0]}",
                FIXTURE
        );
        assertEquals(List.of("{\"user\":\"jinto\",\"top_tag\":\"java\"}"), active);

        List<String> totalScore = runCompact("[.users[].score] | add", FIXTURE);
        assertEquals(List.of("255"), totalScore);

        List<String> uniqueTags = runCompact("[.users[].tags[]] | unique", FIXTURE);
        assertEquals(List.of("[\"go\",\"java\",\"rust\",\"ts\"]"), uniqueTags);
    }

    @Test
    void supportsNegativeIndicesSlicesAlternativeOperatorAndBuiltins() {
        assertEquals(List.of("\"arjun\""), runCompact(".users[-1].name", FIXTURE));
        assertEquals(List.of("[1,2]"), runCompact(".[1:3]", "[0,1,2,3,4]"));
        assertEquals(List.of("\"fallback\""), runCompact(".missing // \"fallback\"", FIXTURE));
        assertEquals(List.of("[\"team\",\"users\"]"), runCompact("keys", FIXTURE));
        assertEquals(List.of("true"), runCompact("has(\"users\")", FIXTURE));
        assertEquals(List.of(), runCompact(".team.invalid?", FIXTURE));
    }

    @Test
    void throwsOnInvalidQueryOrDivisionByZero() {
        assertThrows(JqException.class, () -> FilterParser.compile(".users["));
        assertThrows(JqException.class, () -> runCompact("10 / 0", "null"));
    }

    @Test
    void demoEngineExecutesFilterAndRendersAst() {
        DemoEngine eng = new DemoEngine();
        String resp = eng.dispatchJson("{\"filter\":\".a + .b\",\"source\":\"{\\\"a\\\":20,\\\"b\\\":22}\",\"compact\":\"true\"}");
        assertTrue(resp.contains("\"ok\":true"));
        assertTrue(resp.contains("\"output\":\"42\""));
        assertTrue(DemoEngine.runCliDemo().contains("sort_by(.loc)"));
    }
}
