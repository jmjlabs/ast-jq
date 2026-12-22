package io.jmjlabs.jq;

import java.util.ArrayList;
import java.util.List;

public final class FilterParser {
    private enum TokKind {
        DOT, PIPE, COMMA, QUESTION, COLON, SEMI,
        LBRACK, RBRACK, LBRACE, RBRACE, LPAREN, RPAREN,
        OP, IDENT, STRING, NUMBER, EOF
    }

    private record QTok(TokKind kind, String text, int pos) {}

    private final List<QTok> toks;
    private int cur;

    private FilterParser(List<QTok> toks) {
        this.toks = toks;
    }

    public static FilterExpr compile(String query) {
        if (query == null || query.trim().isEmpty()) {
            return new FilterExpr.Identity();
        }
        List<QTok> tokens = lexQuery(query);
        FilterParser p = new FilterParser(tokens);
        FilterExpr root = p.parsePipe();
        if (p.peek().kind() != TokKind.EOF) {
            throw new JqException("Unexpected token '" + p.peek().text() + "' at position " + p.peek().pos());
        }
        return root;
    }

    // Precedence (low -> high):
    // 1. Pipe '|'
    // 2. Comma ','
    // 3. '//' alternative
    // 4. 'or'
    // 5. 'and'
    // 6. Comparisons '==', '!=', '<', '<=', '>', '>='
    // 7. Additive '+', '-'
    // 8. Multiplicative '*', '/', '%'
    // 9. Postfix chains (.field, [idx], [a:b], [])
    private FilterExpr parsePipe() {
        FilterExpr left = parseComma();
        while (peek().kind() == TokKind.PIPE) {
            advance();
            FilterExpr right = parseComma();
            left = new FilterExpr.Pipe(left, right);
        }
        return left;
    }

    private FilterExpr parseComma() {
        FilterExpr left = parseAlternative();
        while (peek().kind() == TokKind.COMMA) {
            advance();
            FilterExpr right = parseAlternative();
            left = new FilterExpr.Comma(left, right);
        }
        return left;
    }

    private FilterExpr parseAlternative() {
        FilterExpr left = parseOr();
        while (isOp("//")) {
            advance();
            left = new FilterExpr.BinaryOp("//", left, parseOr());
        }
        return left;
    }

    private FilterExpr parseOr() {
        FilterExpr left = parseAnd();
        while (isIdent("or")) {
            advance();
            left = new FilterExpr.BinaryOp("or", left, parseAnd());
        }
        return left;
    }

    private FilterExpr parseAnd() {
        FilterExpr left = parseCompare();
        while (isIdent("and")) {
            advance();
            left = new FilterExpr.BinaryOp("and", left, parseCompare());
        }
        return left;
    }

    private FilterExpr parseCompare() {
        FilterExpr left = parseAdditive();
        while (isOp("==") || isOp("!=") || isOp("<") || isOp("<=") || isOp(">") || isOp(">=")) {
            String op = advance().text();
            left = new FilterExpr.BinaryOp(op, left, parseAdditive());
        }
        return left;
    }

    private FilterExpr parseAdditive() {
        FilterExpr left = parseMultiplicative();
        while (isOp("+") || isOp("-")) {
            String op = advance().text();
            left = new FilterExpr.BinaryOp(op, left, parseMultiplicative());
        }
        return left;
    }

    private FilterExpr parseMultiplicative() {
        FilterExpr left = parseUnary();
        while (isOp("*") || isOp("/") || isOp("%")) {
            String op = advance().text();
            left = new FilterExpr.BinaryOp(op, left, parseUnary());
        }
        return left;
    }

    private FilterExpr parseUnary() {
        if (isOp("-")) {
            advance();
            return new FilterExpr.BinaryOp("-", new FilterExpr.Literal(new JsonNode.NumberNode("0", 0.0)), parseUnary());
        }
        return parsePostfix();
    }

    private FilterExpr parsePostfix() {
        FilterExpr base = parsePrimary();
        while (true) {
            if (peek().kind() == TokKind.DOT) {
                advance();
                FilterExpr step = parseDotMemberOrIdentity();
                base = chain(base, step);
            } else if (peek().kind() == TokKind.LBRACK) {
                FilterExpr step = parseBracketStep();
                base = chain(base, step);
            } else if (isIdent("not") && !(base instanceof FilterExpr.Identity)) {
                // In jq, 'not' is a builtin filter typically piped (`x | not`)
                break;
            } else {
                break;
            }
        }
        return base;
    }

    private FilterExpr parsePrimary() {
        QTok t = peek();
        switch (t.kind()) {
            case DOT -> {
                advance();
                if (peek().kind() == TokKind.IDENT || peek().kind() == TokKind.STRING) {
                    return parseDotMemberOrIdentity();
                }
                if (peek().kind() == TokKind.LBRACK) {
                    return parseBracketStep();
                }
                return new FilterExpr.Identity();
            }
            case LPAREN -> {
                advance();
                FilterExpr inner = parsePipe();
                expect(TokKind.RPAREN, "')'");
                return inner;
            }
            case LBRACK -> {
                advance();
                if (peek().kind() == TokKind.RBRACK) {
                    advance();
                    return new FilterExpr.ArrayConstruct(null);
                }
                FilterExpr gen = parsePipe();
                expect(TokKind.RBRACK, "']'");
                return new FilterExpr.ArrayConstruct(gen);
            }
            case LBRACE -> {
                return parseObjectConstruct();
            }
            case STRING -> {
                advance();
                return new FilterExpr.Literal(new JsonNode.StringNode(t.text()));
            }
            case NUMBER -> {
                advance();
                return new FilterExpr.Literal(new JsonNode.NumberNode(t.text(), Double.parseDouble(t.text())));
            }
            case IDENT -> {
                advance();
                String id = t.text();
                if ("true".equals(id)) {
                    return new FilterExpr.Literal(new JsonNode.BooleanNode(true));
                }
                if ("false".equals(id)) {
                    return new FilterExpr.Literal(new JsonNode.BooleanNode(false));
                }
                if ("null".equals(id)) {
                    return new FilterExpr.Literal(JsonNode.NullNode.INSTANCE);
                }
                if ("not".equals(id)) {
                    return new FilterExpr.NotOp(new FilterExpr.Identity());
                }
                List<FilterExpr> args = new ArrayList<>();
                if (peek().kind() == TokKind.LPAREN) {
                    advance();
                    if (peek().kind() != TokKind.RPAREN) {
                        args.add(parsePipe());
                        while (peek().kind() == TokKind.SEMI) {
                            advance();
                            args.add(parsePipe());
                        }
                    }
                    expect(TokKind.RPAREN, "')'");
                }
                return new FilterExpr.BuiltinCall(id, args);
            }
            default -> throw new JqException("Unexpected token '" + t.text() + "' at position " + t.pos());
        }
    }

    private FilterExpr parseDotMemberOrIdentity() {
        QTok t = peek();
        if (t.kind() == TokKind.IDENT || t.kind() == TokKind.STRING) {
            advance();
            boolean opt = matchOptionalQuestion();
            return new FilterExpr.FieldAccess(t.text(), opt);
        }
        throw new JqException("Expected field identifier after '.' at position " + t.pos());
    }

    private FilterExpr parseBracketStep() {
        expect(TokKind.LBRACK, "'['");
        if (peek().kind() == TokKind.RBRACK) {
            advance();
            boolean opt = matchOptionalQuestion();
            return new FilterExpr.IteratorAccess(opt);
        }
        if (peek().kind() == TokKind.STRING) {
            String key = advance().text();
            expect(TokKind.RBRACK, "']'");
            boolean opt = matchOptionalQuestion();
            return new FilterExpr.FieldAccess(key, opt);
        }

        Integer start = null;
        if (peek().kind() != TokKind.COLON) {
            start = parseSignedInt();
        }
        if (peek().kind() == TokKind.COLON) {
            advance();
            Integer end = null;
            if (peek().kind() != TokKind.RBRACK) {
                end = parseSignedInt();
            }
            expect(TokKind.RBRACK, "']'");
            boolean opt = matchOptionalQuestion();
            return new FilterExpr.SliceAccess(start, end, opt);
        }

        expect(TokKind.RBRACK, "']'");
        boolean opt = matchOptionalQuestion();
        return new FilterExpr.IndexAccess(start == null ? 0 : start, opt);
    }

    private FilterExpr parseObjectConstruct() {
        expect(TokKind.LBRACE, "'{'");
        List<FilterExpr.ObjectEntry> entries = new ArrayList<>();
        if (peek().kind() == TokKind.RBRACE) {
            advance();
            return new FilterExpr.ObjectConstruct(entries);
        }

        while (true) {
            FilterExpr keyExpr;
            FilterExpr valExpr;
            QTok kTok = peek();
            if (kTok.kind() == TokKind.LPAREN) {
                advance();
                keyExpr = parsePipe();
                expect(TokKind.RPAREN, "')'");
                expect(TokKind.COLON, "':'");
                valExpr = parseObjectValueExpr();
            } else if (kTok.kind() == TokKind.IDENT || kTok.kind() == TokKind.STRING) {
                advance();
                keyExpr = new FilterExpr.Literal(new JsonNode.StringNode(kTok.text()));
                if (peek().kind() == TokKind.COLON) {
                    advance();
                    valExpr = parseObjectValueExpr();
                } else {
                    // Shorthand `{ name }` -> `{ "name": .name }`
                    valExpr = new FilterExpr.FieldAccess(kTok.text(), false);
                }
            } else {
                throw new JqException("Expected object key identifier or string at position " + kTok.pos());
            }

            entries.add(new FilterExpr.ObjectEntry(keyExpr, valExpr));
            if (peek().kind() == TokKind.COMMA) {
                advance();
            } else {
                break;
            }
        }
        expect(TokKind.RBRACE, "'}'");
        return new FilterExpr.ObjectConstruct(entries);
    }

    // Object values bind tighter than ',' (so '{a: .x | .y, b: .z}' parses cleanly without extra parens)
    private FilterExpr parseObjectValueExpr() {
        FilterExpr left = parseAlternative();
        while (peek().kind() == TokKind.PIPE) {
            advance();
            left = new FilterExpr.Pipe(left, parseAlternative());
        }
        return left;
    }

    private int parseSignedInt() {
        int sign = 1;
        if (isOp("-")) {
            advance();
            sign = -1;
        }
        QTok t = peek();
        if (t.kind() != TokKind.NUMBER) {
            throw new JqException("Expected integer index in '[...]' at position " + t.pos());
        }
        advance();
        return sign * Integer.parseInt(t.text());
    }

    private static FilterExpr chain(FilterExpr left, FilterExpr right) {
        if (left instanceof FilterExpr.Identity) {
            return right;
        }
        return new FilterExpr.Pipe(left, right);
    }

    private boolean matchOptionalQuestion() {
        if (peek().kind() == TokKind.QUESTION) {
            advance();
            return true;
        }
        return false;
    }

    private boolean isOp(String text) {
        return peek().kind() == TokKind.OP && peek().text().equals(text);
    }

    private boolean isIdent(String text) {
        return peek().kind() == TokKind.IDENT && peek().text().equals(text);
    }

    private void expect(TokKind kind, String label) {
        if (peek().kind() != kind) {
            throw new JqException("Expected " + label + " but found '" + peek().text() + "' at position " + peek().pos());
        }
        advance();
    }

    private QTok peek() {
        return toks.get(cur);
    }

    private QTok advance() {
        QTok t = toks.get(cur);
        if (cur < toks.size() - 1) {
            cur++;
        }
        return t;
    }

    private static List<QTok> lexQuery(String q) {
        List<QTok> out = new ArrayList<>();
        int i = 0;
        while (i < q.length()) {
            char c = q.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            int pos = i;
            switch (c) {
                case '.' -> {
                    out.add(new QTok(TokKind.DOT, ".", pos));
                    i++;
                }
                case '|' -> {
                    out.add(new QTok(TokKind.PIPE, "|", pos));
                    i++;
                }
                case ',' -> {
                    out.add(new QTok(TokKind.COMMA, ",", pos));
                    i++;
                }
                case '?' -> {
                    out.add(new QTok(TokKind.QUESTION, "?", pos));
                    i++;
                }
                case ':' -> {
                    out.add(new QTok(TokKind.COLON, ":", pos));
                    i++;
                }
                case ';' -> {
                    out.add(new QTok(TokKind.SEMI, ";", pos));
                    i++;
                }
                case '[' -> {
                    out.add(new QTok(TokKind.LBRACK, "[", pos));
                    i++;
                }
                case ']' -> {
                    out.add(new QTok(TokKind.RBRACK, "]", pos));
                    i++;
                }
                case '{' -> {
                    out.add(new QTok(TokKind.LBRACE, "{", pos));
                    i++;
                }
                case '}' -> {
                    out.add(new QTok(TokKind.RBRACE, "}", pos));
                    i++;
                }
                case '(' -> {
                    out.add(new QTok(TokKind.LPAREN, "(", pos));
                    i++;
                }
                case ')' -> {
                    out.add(new QTok(TokKind.RPAREN, ")", pos));
                    i++;
                }
                case '"' -> {
                    i++;
                    StringBuilder sb = new StringBuilder();
                    boolean closed = false;
                    while (i < q.length()) {
                        char sc = q.charAt(i++);
                        if (sc == '"') {
                            closed = true;
                            break;
                        }
                        if (sc == '\\' && i < q.length()) {
                            char esc = q.charAt(i++);
                            switch (esc) {
                                case 'n' -> sb.append('\n');
                                case 't' -> sb.append('\t');
                                case 'r' -> sb.append('\r');
                                case '"' -> sb.append('"');
                                case '\\' -> sb.append('\\');
                                default -> sb.append(esc);
                            }
                        } else {
                            sb.append(sc);
                        }
                    }
                    if (!closed) {
                        throw new JqException("Unterminated string literal in jq filter at position " + pos);
                    }
                    out.add(new QTok(TokKind.STRING, sb.toString(), pos));
                }
                default -> {
                    if (i + 1 < q.length()) {
                        String two = q.substring(i, i + 2);
                        if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=") || two.equals("//")) {
                            out.add(new QTok(TokKind.OP, two, pos));
                            i += 2;
                            continue;
                        }
                    }
                    if (c == '<' || c == '>' || c == '+' || c == '-' || c == '*' || c == '/' || c == '%') {
                        out.add(new QTok(TokKind.OP, String.valueOf(c), pos));
                        i++;
                        continue;
                    }
                    if (c >= '0' && c <= '9') {
                        int start = i;
                        while (i < q.length() && ((q.charAt(i) >= '0' && q.charAt(i) <= '9') || q.charAt(i) == '.')) {
                            i++;
                        }
                        out.add(new QTok(TokKind.NUMBER, q.substring(start, i), pos));
                        continue;
                    }
                    if (Character.isLetter(c) || c == '_') {
                        int start = i;
                        while (i < q.length() && (Character.isLetterOrDigit(q.charAt(i)) || q.charAt(i) == '_')) {
                            i++;
                        }
                        out.add(new QTok(TokKind.IDENT, q.substring(start, i), pos));
                        continue;
                    }
                    throw new JqException("Unexpected character '" + c + "' in jq filter at position " + pos);
                }
            }
        }
        out.add(new QTok(TokKind.EOF, "", q.length()));
        return out;
    }
}
