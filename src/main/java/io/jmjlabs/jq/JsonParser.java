package io.jmjlabs.jq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class JsonParser {
    private final List<Token> tokens;
    private final int maxDepth;
    private final boolean rejectDuplicateKeys;
    private int cursor;

    public record Options(int maxDepth, boolean rejectDuplicateKeys) {
        public static Options defaults() {
            return new Options(512, false);
        }
    }

    private JsonParser(List<Token> tokens, Options options) {
        this.tokens = tokens;
        this.maxDepth = options.maxDepth() <= 0 ? 512 : options.maxDepth();
        this.rejectDuplicateKeys = options.rejectDuplicateKeys();
    }

    public static JsonNode parse(String input) {
        return parse(input, Options.defaults());
    }

    public static JsonNode parse(String input, Options options) {
        List<Token> toks = new JsonLexer(input).tokenize();
        JsonParser parser = new JsonParser(toks, options);
        JsonNode root = parser.parseValue(0);
        Token trailing = parser.peek();
        if (trailing.type() != TokenType.EOF) {
            throw new JsonSyntaxException(
                    "Unexpected trailing token '" + trailing.lexeme() + "'",
                    trailing.line(),
                    trailing.column(),
                    trailing.offset()
            );
        }
        return root;
    }

    private JsonNode parseValue(int depth) {
        Token t = peek();
        if (depth > maxDepth) {
            throw new JsonSyntaxException("Maximum JSON nesting depth (" + maxDepth + ") exceeded", t.line(), t.column(), t.offset());
        }
        return switch (t.type()) {
            case LEFT_BRACE -> parseObject(depth + 1);
            case LEFT_BRACKET -> parseArray(depth + 1);
            case STRING -> {
                advance();
                yield new JsonNode.StringNode(t.lexeme());
            }
            case NUMBER -> {
                advance();
                double val;
                try {
                    val = Double.parseDouble(t.lexeme());
                } catch (NumberFormatException ex) {
                    throw new JsonSyntaxException("Invalid numeric value '" + t.lexeme() + "'", t.line(), t.column(), t.offset());
                }
                if (Double.isInfinite(val) || Double.isNaN(val)) {
                    throw new JsonSyntaxException("Numeric value out of IEEE-754 double range", t.line(), t.column(), t.offset());
                }
                yield new JsonNode.NumberNode(t.lexeme(), val);
            }
            case TRUE -> {
                advance();
                yield new JsonNode.BooleanNode(true);
            }
            case FALSE -> {
                advance();
                yield new JsonNode.BooleanNode(false);
            }
            case NULL -> {
                advance();
                yield JsonNode.NullNode.INSTANCE;
            }
            case EOF -> throw new JsonSyntaxException("Unexpected end of JSON input", t.line(), t.column(), t.offset());
            default -> throw new JsonSyntaxException("Unexpected token '" + t.lexeme() + "'", t.line(), t.column(), t.offset());
        };
    }

    private JsonNode.ObjectNode parseObject(int depth) {
        expect(TokenType.LEFT_BRACE);
        Map<String, JsonNode> members = new LinkedHashMap<>();

        if (peek().type() == TokenType.RIGHT_BRACE) {
            advance();
            return new JsonNode.ObjectNode(members);
        }

        while (true) {
            Token keyTok = peek();
            if (keyTok.type() != TokenType.STRING) {
                throw new JsonSyntaxException("Expected quoted object property name", keyTok.line(), keyTok.column(), keyTok.offset());
            }
            advance();

            Token colon = peek();
            if (colon.type() != TokenType.COLON) {
                throw new JsonSyntaxException("Expected ':' after object property name", colon.line(), colon.column(), colon.offset());
            }
            advance();

            if (rejectDuplicateKeys && members.containsKey(keyTok.lexeme())) {
                throw new JsonSyntaxException(
                        "Duplicate object key '" + keyTok.lexeme() + "'",
                        keyTok.line(),
                        keyTok.column(),
                        keyTok.offset()
                );
            }

            JsonNode val = parseValue(depth);
            members.put(keyTok.lexeme(), val);

            Token next = peek();
            if (next.type() == TokenType.COMMA) {
                advance();
                if (peek().type() == TokenType.RIGHT_BRACE) {
                    Token close = peek();
                    throw new JsonSyntaxException("Trailing comma is not permitted in JSON object", close.line(), close.column(), close.offset());
                }
            } else if (next.type() == TokenType.RIGHT_BRACE) {
                advance();
                return new JsonNode.ObjectNode(members);
            } else {
                throw new JsonSyntaxException("Expected ',' or '}' in object", next.line(), next.column(), next.offset());
            }
        }
    }

    private JsonNode.ArrayNode parseArray(int depth) {
        expect(TokenType.LEFT_BRACKET);
        List<JsonNode> elems = new ArrayList<>();

        if (peek().type() == TokenType.RIGHT_BRACKET) {
            advance();
            return new JsonNode.ArrayNode(elems);
        }

        while (true) {
            elems.add(parseValue(depth));
            Token next = peek();
            if (next.type() == TokenType.COMMA) {
                advance();
                if (peek().type() == TokenType.RIGHT_BRACKET) {
                    Token close = peek();
                    throw new JsonSyntaxException("Trailing comma is not permitted in JSON array", close.line(), close.column(), close.offset());
                }
            } else if (next.type() == TokenType.RIGHT_BRACKET) {
                advance();
                return new JsonNode.ArrayNode(elems);
            } else {
                throw new JsonSyntaxException("Expected ',' or ']' in array", next.line(), next.column(), next.offset());
            }
        }
    }

    private Token expect(TokenType type) {
        Token t = peek();
        if (t.type() != type) {
            throw new JsonSyntaxException("Expected " + type + " but found " + t.type(), t.line(), t.column(), t.offset());
        }
        return advance();
    }

    private Token peek() {
        return tokens.get(cursor);
    }

    private Token advance() {
        Token t = tokens.get(cursor);
        if (cursor < tokens.size() - 1) {
            cursor++;
        }
        return t;
    }
}
