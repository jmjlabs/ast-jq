package io.jmjlabs.jq;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public sealed interface JsonNode permits
        JsonNode.ObjectNode,
        JsonNode.ArrayNode,
        JsonNode.StringNode,
        JsonNode.NumberNode,
        JsonNode.BooleanNode,
        JsonNode.NullNode {

    String typeName();

    record ObjectNode(Map<String, JsonNode> members) implements JsonNode {
        public ObjectNode {
            members = Collections.unmodifiableMap(new LinkedHashMap<>(members));
        }

        @Override
        public String typeName() {
            return "object";
        }
    }

    record ArrayNode(List<JsonNode> elements) implements JsonNode {
        public ArrayNode {
            elements = List.copyOf(elements);
        }

        @Override
        public String typeName() {
            return "array";
        }
    }

    record StringNode(String value) implements JsonNode {
        @Override
        public String typeName() {
            return "string";
        }
    }

    record NumberNode(String rawText, double doubleValue) implements JsonNode {
        @Override
        public String typeName() {
            return "number";
        }
    }

    record BooleanNode(boolean value) implements JsonNode {
        @Override
        public String typeName() {
            return "boolean";
        }
    }

    record NullNode() implements JsonNode {
        public static final NullNode INSTANCE = new NullNode();

        @Override
        public String typeName() {
            return "null";
        }
    }

    static String toCompactJson(JsonNode node) {
        StringBuilder sb = new StringBuilder();
        writeCompact(node, sb);
        return sb.toString();
    }

    private static void writeCompact(JsonNode node, StringBuilder sb) {
        if (node instanceof ObjectNode obj) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, JsonNode> e : obj.members().entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                writeEscapedString(e.getKey(), sb);
                sb.append(':');
                writeCompact(e.getValue(), sb);
            }
            sb.append('}');
        } else if (node instanceof ArrayNode arr) {
            sb.append('[');
            for (int i = 0; i < arr.elements().size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                writeCompact(arr.elements().get(i), sb);
            }
            sb.append(']');
        } else if (node instanceof StringNode s) {
            writeEscapedString(s.value(), sb);
        } else if (node instanceof NumberNode n) {
            sb.append(n.rawText());
        } else if (node instanceof BooleanNode b) {
            sb.append(b.value());
        } else {
            sb.append("null");
        }
    }

    static void writeEscapedString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append("\\u00");
                        sb.append(Character.forDigit((c >> 4) & 0xF, 16));
                        sb.append(Character.forDigit(c & 0xF, 16));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
