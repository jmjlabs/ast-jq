package io.jmjlabs.jq;

public record Token(
        TokenType type,
        String lexeme,
        int line,
        int column,
        int offset
) {}
