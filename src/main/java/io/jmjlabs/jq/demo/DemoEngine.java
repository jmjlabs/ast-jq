package io.jmjlabs.jq.demo;

import io.jmjlabs.jq.FilterExpr;
import io.jmjlabs.jq.FilterParser;
import io.jmjlabs.jq.JqEvaluator;
import io.jmjlabs.jq.JqException;
import io.jmjlabs.jq.JsonNode;
import io.jmjlabs.jq.JsonParser;
import io.jmjlabs.jq.JsonSyntaxException;
import java.util.List;

public final class DemoEngine {

    public String dispatchJson(String requestJson) {
        String filter = extractField(requestJson, "filter", ".");
        String inputJson = extractField(requestJson, "source", "{\"items\":[1,2,3]}");
        boolean rawStrings = "true".equalsIgnoreCase(extractField(requestJson, "raw_output", "false"));
        boolean compact = "true".equalsIgnoreCase(extractField(requestJson, "compact", "false"));

        try {
            FilterExpr compiled = FilterParser.compile(filter);
            JsonNode doc = JsonParser.parse(inputJson);
            List<JsonNode> results = JqEvaluator.evaluate(compiled, doc);

            StringBuilder outText = new StringBuilder();
            for (int i = 0; i < results.size(); i++) {
                if (i > 0) {
                    outText.append('\n');
                }
                outText.append(JqEvaluator.formatOutput(results.get(i), rawStrings, compact));
            }

            String astDesc = FilterExpr.describeAst(compiled);
            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":true");
            resp.append(",\"result_count\":").append(results.size());
            resp.append(",\"output\":");
            appendEscaped(outText.toString(), resp);
            resp.append(",\"filter_ast\":");
            appendEscaped(astDesc, resp);
            resp.append("}");
            return resp.toString();
        } catch (JqException | JsonSyntaxException ex) {
            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":false,\"error\":");
            appendEscaped(ex.getMessage(), resp);
            resp.append("}");
            return resp.toString();
        }
    }

    public static String runCliDemo() {
        String doc = "{"
                + "\"org\":\"jmjlabs\","
                + "\"repos\":["
                + "{\"name\":\"net-echo-server\",\"lang\":\"Go\",\"done\":true,\"loc\":640},"
                + "{\"name\":\"ast-jq\",\"lang\":\"Java\",\"done\":true,\"loc\":920},"
                + "{\"name\":\"ai-mcp-server\",\"lang\":\"Python\",\"done\":false,\"loc\":480}"
                + "]"
                + "}";
        JsonNode root = JsonParser.parse(doc);

        StringBuilder out = new StringBuilder();
        out.append("=== ast-jq Functional Stream Filter Compiler & Evaluator Demonstration ===\n\n");

        String[] queries = {
                ".repos[] | select(.done) | {service: .name, stack: .lang}",
                "[.repos[].loc] | add",
                ".repos | sort_by(.loc) | map(.name)"
        };

        for (String q : queries) {
            FilterExpr expr = FilterParser.compile(q);
            List<JsonNode> res = JqEvaluator.evaluate(expr, root);
            out.append("Query : ").append(q).append("\n");
            for (JsonNode n : res) {
                out.append("  -> ").append(JqEvaluator.formatOutput(n, false, true)).append("\n");
            }
            out.append("\n");
        }
        return out.toString();
    }

    private static String extractField(String json, String key, String fallback) {
        try {
            JsonNode root = JsonParser.parse(json);
            if (root instanceof JsonNode.ObjectNode obj) {
                JsonNode val = obj.members().get(key);
                if (val instanceof JsonNode.StringNode s) {
                    return s.value();
                }
                if (val instanceof JsonNode.BooleanNode b) {
                    return Boolean.toString(b.value());
                }
            }
        } catch (RuntimeException ignored) {
            // fallback
        }
        return fallback;
    }

    private static void appendEscaped(String s, StringBuilder sb) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> sb.append(c);
                }
            }
        }
        sb.append('"');
    }
}
