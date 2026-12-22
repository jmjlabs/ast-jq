package io.jmjlabs.jq;

import java.util.ArrayList;
import java.util.List;

public final class JsonLexer {
    private final String src;
    private int pos;
    private int line = 1;
    private int col = 1;

    public JsonLexer(String source) {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        this.src = source;
    }

    public List<Token> tokenize() {
        List<Token> out = new ArrayList<>();
        while (true) {
            skipWhitespace();
            int tokLine = line;
            int tokCol = col;
            int tokOff = pos;
            if (pos >= src.length()) {
                out.add(new Token(TokenType.EOF, "", tokLine, tokCol, tokOff));
                return out;
            }

            char c = advance();
            switch (c) {
                case '{' -> out.add(new Token(TokenType.LEFT_BRACE, "{", tokLine, tokCol, tokOff));
                case '}' -> out.add(new Token(TokenType.RIGHT_BRACE, "}", tokLine, tokCol, tokOff));
                case '[' -> out.add(new Token(TokenType.LEFT_BRACKET, "[", tokLine, tokCol, tokOff));
                case ']' -> out.add(new Token(TokenType.RIGHT_BRACKET, "]", tokLine, tokCol, tokOff));
                case ':' -> out.add(new Token(TokenType.COLON, ":", tokLine, tokCol, tokOff));
                case ',' -> out.add(new Token(TokenType.COMMA, ",", tokLine, tokCol, tokOff));
                case '"' -> out.add(readString(tokLine, tokCol, tokOff));
                case 't' -> {
                    expectKeyword("rue", "true", tokLine, tokCol, tokOff);
                    out.add(new Token(TokenType.TRUE, "true", tokLine, tokCol, tokOff));
                }
                case 'f' -> {
                    expectKeyword("alse", "false", tokLine, tokCol, tokOff);
                    out.add(new Token(TokenType.FALSE, "false", tokLine, tokCol, tokOff));
                }
                case 'n' -> {
                    expectKeyword("ull", "null", tokLine, tokCol, tokOff);
                    out.add(new Token(TokenType.NULL, "null", tokLine, tokCol, tokOff));
                }
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        out.add(readNumber(c, tokLine, tokCol, tokOff));
                    } else {
                        throw new JsonSyntaxException("Unexpected character '" + c + "'", tokLine, tokCol, tokOff);
                    }
                }
            }
        }
    }

    private void skipWhitespace() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                advance();
            } else {
                break;
            }
        }
    }

    private Token readString(int tokLine, int tokCol, int tokOff) {
        StringBuilder sb = new StringBuilder();
        while (pos < src.length()) {
            char c = advance();
            if (c == '"') {
                return new Token(TokenType.STRING, sb.toString(), tokLine, tokCol, tokOff);
            }
            if (c < 0x20) {
                throw new JsonSyntaxException("Unescaped control character in string literal", line, col - 1, pos - 1);
            }
            if (c == '\\') {
                if (pos >= src.length()) {
                    throw new JsonSyntaxException("Unterminated escape sequence", line, col, pos);
                }
                int escLine = line;
                int escCol = col - 1;
                int escOff = pos - 1;
                char esc = advance();
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        char hi = readHexQuad(escLine, escCol, escOff);
                        if (Character.isLowSurrogate(hi)) {
                            throw new JsonSyntaxException("Unpaired UTF-16 low surrogate escape", escLine, escCol, escOff);
                        }
                        if (Character.isHighSurrogate(hi)) {
                            if (pos + 1 >= src.length() || src.charAt(pos) != '\\' || src.charAt(pos + 1) != 'u') {
                                throw new JsonSyntaxException("Missing UTF-16 low surrogate after high surrogate", escLine, escCol, escOff);
                            }
                            advance();
                            advance();
                            char lo = readHexQuad(line, col - 2, pos - 2);
                            if (!Character.isLowSurrogate(lo)) {
                                throw new JsonSyntaxException("Expected UTF-16 low surrogate in surrogate pair", escLine, escCol, escOff);
                            }
                            sb.append(hi);
                            sb.append(lo);
                        } else {
                            sb.append(hi);
                        }
                    }
                    default -> throw new JsonSyntaxException("Invalid escape character '\\" + esc + "'", escLine, escCol, escOff);
                }
            } else {
                sb.append(c);
            }
        }
        throw new JsonSyntaxException("Unterminated string literal", tokLine, tokCol, tokOff);
    }

    private char readHexQuad(int errLine, int errCol, int errOff) {
        if (pos + 4 > src.length()) {
            throw new JsonSyntaxException("Incomplete \\uXXXX hex escape", errLine, errCol, errOff);
        }
        int code = 0;
        for (int i = 0; i < 4; i++) {
            char h = advance();
            int digit = Character.digit(h, 16);
            if (digit < 0) {
                throw new JsonSyntaxException("Invalid hex digit '" + h + "' in \\uXXXX escape", errLine, errCol, errOff);
            }
            code = (code << 4) | digit;
        }
        return (char) code;
    }

    private Token readNumber(char first, int tokLine, int tokCol, int tokOff) {
        StringBuilder sb = new StringBuilder();
        sb.append(first);

        if (first == '-') {
            if (pos >= src.length() || !isDigit(src.charAt(pos))) {
                throw new JsonSyntaxException("Minus sign must be followed by digits", tokLine, tokCol, tokOff);
            }
            first = advance();
            sb.append(first);
        }

        if (first == '0') {
            if (pos < src.length() && isDigit(src.charAt(pos))) {
                throw new JsonSyntaxException("Leading zeros are not permitted in RFC 8259 numbers", line, col, pos);
            }
        } else {
            while (pos < src.length() && isDigit(src.charAt(pos))) {
                sb.append(advance());
            }
        }

        if (pos < src.length() && src.charAt(pos) == '.') {
            sb.append(advance());
            if (pos >= src.length() || !isDigit(src.charAt(pos))) {
                throw new JsonSyntaxException("Decimal point must be followed by at least one digit", tokLine, tokCol, tokOff);
            }
            while (pos < src.length() && isDigit(src.charAt(pos))) {
                sb.append(advance());
            }
        }

        if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
            sb.append(advance());
            if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                sb.append(advance());
            }
            if (pos >= src.length() || !isDigit(src.charAt(pos))) {
                throw new JsonSyntaxException("Exponent must contain at least one digit", tokLine, tokCol, tokOff);
            }
            while (pos < src.length() && isDigit(src.charAt(pos))) {
                sb.append(advance());
            }
        }

        return new Token(TokenType.NUMBER, sb.toString(), tokLine, tokCol, tokOff);
    }

    private void expectKeyword(String tail, String full, int tokLine, int tokCol, int tokOff) {
        for (int i = 0; i < tail.length(); i++) {
            if (pos >= src.length() || advance() != tail.charAt(i)) {
                throw new JsonSyntaxException("Invalid literal (expected '" + full + "')", tokLine, tokCol, tokOff);
            }
        }
        if (pos < src.length() && Character.isLetterOrDigit(src.charAt(pos))) {
            throw new JsonSyntaxException("Unexpected trailing characters on literal '" + full + "'", tokLine, tokCol, tokOff);
        }
    }

    private char advance() {
        char c = src.charAt(pos++);
        if (c == '\n') {
            line++;
            col = 1;
        } else {
            col++;
        }
        return c;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
