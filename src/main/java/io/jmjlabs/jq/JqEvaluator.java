package io.jmjlabs.jq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class JqEvaluator {
    private JqEvaluator() {}

    public static List<JsonNode> evaluate(FilterExpr expr, JsonNode input) {
        if (expr instanceof FilterExpr.Identity) {
            return List.of(input);
        }
        if (expr instanceof FilterExpr.Literal lit) {
            return List.of(lit.value());
        }
        if (expr instanceof FilterExpr.FieldAccess fa) {
            return evalField(input, fa);
        }
        if (expr instanceof FilterExpr.IndexAccess ia) {
            return evalIndex(input, ia);
        }
        if (expr instanceof FilterExpr.SliceAccess sa) {
            return evalSlice(input, sa);
        }
        if (expr instanceof FilterExpr.IteratorAccess it) {
            return evalIterator(input, it.optional());
        }
        if (expr instanceof FilterExpr.Pipe pipe) {
            List<JsonNode> mid = evaluate(pipe.left(), input);
            List<JsonNode> out = new ArrayList<>();
            for (JsonNode item : mid) {
                out.addAll(evaluate(pipe.right(), item));
            }
            return out;
        }
        if (expr instanceof FilterExpr.Comma comma) {
            List<JsonNode> out = new ArrayList<>(evaluate(comma.left(), input));
            out.addAll(evaluate(comma.right(), input));
            return out;
        }
        if (expr instanceof FilterExpr.NotOp notOp) {
            List<JsonNode> vals = evaluate(notOp.inner(), input);
            List<JsonNode> out = new ArrayList<>(vals.size());
            for (JsonNode v : vals) {
                out.add(new JsonNode.BooleanNode(!isTruthy(v)));
            }
            return out;
        }
        if (expr instanceof FilterExpr.BinaryOp bin) {
            return evalBinary(bin, input);
        }
        if (expr instanceof FilterExpr.ArrayConstruct ac) {
            if (ac.elementGenerator() == null) {
                return List.of(new JsonNode.ArrayNode(List.of()));
            }
            List<JsonNode> collected = evaluate(ac.elementGenerator(), input);
            return List.of(new JsonNode.ArrayNode(collected));
        }
        if (expr instanceof FilterExpr.ObjectConstruct oc) {
            return evalObjectConstruct(oc, input);
        }
        if (expr instanceof FilterExpr.BuiltinCall bc) {
            return evalBuiltin(bc, input);
        }
        throw new JqException("Unsupported filter expression node");
    }

    private static List<JsonNode> evalField(JsonNode input, FilterExpr.FieldAccess fa) {
        if (input instanceof JsonNode.ObjectNode obj) {
            JsonNode val = obj.members().get(fa.field());
            return List.of(val != null ? val : JsonNode.NullNode.INSTANCE);
        }
        if (input instanceof JsonNode.NullNode) {
            return List.of(JsonNode.NullNode.INSTANCE);
        }
        if (fa.optional()) {
            return List.of();
        }
        throw new JqException("Cannot index " + input.typeName() + " with string field \"" + fa.field() + "\"");
    }

    private static List<JsonNode> evalIndex(JsonNode input, FilterExpr.IndexAccess ia) {
        if (input instanceof JsonNode.ArrayNode arr) {
            int size = arr.elements().size();
            int idx = ia.index() < 0 ? size + ia.index() : ia.index();
            if (idx < 0 || idx >= size) {
                return List.of(JsonNode.NullNode.INSTANCE);
            }
            return List.of(arr.elements().get(idx));
        }
        if (input instanceof JsonNode.NullNode) {
            return List.of(JsonNode.NullNode.INSTANCE);
        }
        if (ia.optional()) {
            return List.of();
        }
        throw new JqException("Cannot index " + input.typeName() + " with integer index " + ia.index());
    }

    private static List<JsonNode> evalSlice(JsonNode input, FilterExpr.SliceAccess sa) {
        if (input instanceof JsonNode.ArrayNode arr) {
            int len = arr.elements().size();
            int s = normalizeBound(sa.start(), 0, len);
            int e = normalizeBound(sa.end(), len, len);
            if (e < s) {
                e = s;
            }
            return List.of(new JsonNode.ArrayNode(arr.elements().subList(s, e)));
        }
        if (input instanceof JsonNode.StringNode str) {
            int len = str.value().length();
            int s = normalizeBound(sa.start(), 0, len);
            int e = normalizeBound(sa.end(), len, len);
            if (e < s) {
                e = s;
            }
            return List.of(new JsonNode.StringNode(str.value().substring(s, e)));
        }
        if (sa.optional()) {
            return List.of();
        }
        throw new JqException("Cannot slice value of type " + input.typeName());
    }

    private static int normalizeBound(Integer bound, int defaultVal, int len) {
        if (bound == null) {
            return defaultVal;
        }
        int b = bound < 0 ? len + bound : bound;
        return Math.max(0, Math.min(len, b));
    }

    private static List<JsonNode> evalIterator(JsonNode input, boolean optional) {
        if (input instanceof JsonNode.ArrayNode arr) {
            return new ArrayList<>(arr.elements());
        }
        if (input instanceof JsonNode.ObjectNode obj) {
            return new ArrayList<>(obj.members().values());
        }
        if (optional) {
            return List.of();
        }
        throw new JqException("Cannot iterate over scalar type " + input.typeName());
    }

    private static List<JsonNode> evalObjectConstruct(FilterExpr.ObjectConstruct oc, JsonNode input) {
        List<Map<String, JsonNode>> partials = new ArrayList<>();
        partials.add(new LinkedHashMap<>());

        for (FilterExpr.ObjectEntry entry : oc.entries()) {
            List<JsonNode> keys = evaluate(entry.keyExpr(), input);
            List<JsonNode> vals = evaluate(entry.valueExpr(), input);
            List<Map<String, JsonNode>> nextPartials = new ArrayList<>();

            for (Map<String, JsonNode> base : partials) {
                for (JsonNode kNode : keys) {
                    if (!(kNode instanceof JsonNode.StringNode ks)) {
                        throw new JqException("Object key expression must evaluate to string");
                    }
                    for (JsonNode vNode : vals) {
                        Map<String, JsonNode> copy = new LinkedHashMap<>(base);
                        copy.put(ks.value(), vNode);
                        nextPartials.add(copy);
                    }
                }
            }
            partials = nextPartials;
        }

        List<JsonNode> out = new ArrayList<>(partials.size());
        for (Map<String, JsonNode> m : partials) {
            out.add(new JsonNode.ObjectNode(m));
        }
        return out;
    }

    private static List<JsonNode> evalBinary(FilterExpr.BinaryOp bin, JsonNode input) {
        String op = bin.op();
        if ("//".equals(op)) {
            List<JsonNode> leftVals = evaluate(bin.left(), input);
            List<JsonNode> truthy = new ArrayList<>();
            for (JsonNode lv : leftVals) {
                if (isTruthy(lv)) {
                    truthy.add(lv);
                }
            }
            return !truthy.isEmpty() ? truthy : evaluate(bin.right(), input);
        }

        List<JsonNode> lefts = evaluate(bin.left(), input);
        List<JsonNode> rights = evaluate(bin.right(), input);
        List<JsonNode> out = new ArrayList<>();

        for (JsonNode l : lefts) {
            for (JsonNode r : rights) {
                out.add(applyBinaryPair(op, l, r));
            }
        }
        return out;
    }

    private static JsonNode applyBinaryPair(String op, JsonNode l, JsonNode r) {
        return switch (op) {
            case "and" -> new JsonNode.BooleanNode(isTruthy(l) && isTruthy(r));
            case "or" -> new JsonNode.BooleanNode(isTruthy(l) || isTruthy(r));
            case "==" -> new JsonNode.BooleanNode(compareNodes(l, r) == 0);
            case "!=" -> new JsonNode.BooleanNode(compareNodes(l, r) != 0);
            case "<" -> new JsonNode.BooleanNode(compareNodes(l, r) < 0);
            case "<=" -> new JsonNode.BooleanNode(compareNodes(l, r) <= 0);
            case ">" -> new JsonNode.BooleanNode(compareNodes(l, r) > 0);
            case ">=" -> new JsonNode.BooleanNode(compareNodes(l, r) >= 0);
            case "+" -> addNodes(l, r);
            case "-" -> numericOp(l, r, '-');
            case "*" -> numericOp(l, r, '*');
            case "/" -> numericOp(l, r, '/');
            case "%" -> numericOp(l, r, '%');
            default -> throw new JqException("Unsupported binary operator '" + op + "'");
        };
    }

    private static JsonNode addNodes(JsonNode l, JsonNode r) {
        if (l instanceof JsonNode.NullNode) {
            return r;
        }
        if (r instanceof JsonNode.NullNode) {
            return l;
        }
        if (l instanceof JsonNode.NumberNode nl && r instanceof JsonNode.NumberNode nr) {
            return makeNumber(nl.doubleValue() + nr.doubleValue());
        }
        if (l instanceof JsonNode.StringNode sl && r instanceof JsonNode.StringNode sr) {
            return new JsonNode.StringNode(sl.value() + sr.value());
        }
        if (l instanceof JsonNode.ArrayNode al && r instanceof JsonNode.ArrayNode ar) {
            List<JsonNode> merged = new ArrayList<>(al.elements());
            merged.addAll(ar.elements());
            return new JsonNode.ArrayNode(merged);
        }
        if (l instanceof JsonNode.ObjectNode ol && r instanceof JsonNode.ObjectNode or) {
            Map<String, JsonNode> merged = new LinkedHashMap<>(ol.members());
            merged.putAll(or.members());
            return new JsonNode.ObjectNode(merged);
        }
        throw new JqException("Cannot add " + l.typeName() + " and " + r.typeName());
    }

    private static JsonNode numericOp(JsonNode l, JsonNode r, char op) {
        if (!(l instanceof JsonNode.NumberNode nl) || !(r instanceof JsonNode.NumberNode nr)) {
            throw new JqException("Arithmetic '" + op + "' requires numeric operands");
        }
        double a = nl.doubleValue();
        double b = nr.doubleValue();
        if ((op == '/' || op == '%') && b == 0.0) {
            throw new JqException("Division by zero");
        }
        double res = switch (op) {
            case '-' -> a - b;
            case '*' -> a * b;
            case '/' -> a / b;
            default -> a % b;
        };
        return makeNumber(res);
    }

    private static List<JsonNode> evalBuiltin(FilterExpr.BuiltinCall bc, JsonNode input) {
        String fn = bc.name();
        List<FilterExpr> args = bc.args();

        return switch (fn) {
            case "empty" -> List.of();
            case "type" -> List.of(new JsonNode.StringNode(input.typeName()));
            case "length" -> List.of(evalLength(input));
            case "keys", "keys_unsorted" -> {
                if (input instanceof JsonNode.ObjectNode obj) {
                    List<String> ks = new ArrayList<>(obj.members().keySet());
                    if ("keys".equals(fn)) {
                        Collections.sort(ks);
                    }
                    List<JsonNode> out = new ArrayList<>(ks.size());
                    for (String k : ks) {
                        out.add(new JsonNode.StringNode(k));
                    }
                    yield List.of(new JsonNode.ArrayNode(out));
                }
                if (input instanceof JsonNode.ArrayNode arr) {
                    List<JsonNode> out = new ArrayList<>(arr.elements().size());
                    for (int i = 0; i < arr.elements().size(); i++) {
                        out.add(makeNumber(i));
                    }
                    yield List.of(new JsonNode.ArrayNode(out));
                }
                throw new JqException("keys() requires object or array");
            }
            case "values" -> {
                if (input instanceof JsonNode.ObjectNode obj) {
                    yield List.of(new JsonNode.ArrayNode(new ArrayList<>(obj.members().values())));
                }
                if (input instanceof JsonNode.ArrayNode) {
                    yield List.of(input);
                }
                throw new JqException("values() requires object or array");
            }
            case "select" -> {
                requireArity(fn, args, 1);
                List<JsonNode> conds = evaluate(args.get(0), input);
                for (JsonNode c : conds) {
                    if (isTruthy(c)) {
                        yield List.of(input);
                    }
                }
                yield List.of();
            }
            case "map" -> {
                requireArity(fn, args, 1);
                List<JsonNode> items = evalIterator(input, false);
                List<JsonNode> mapped = new ArrayList<>();
                for (JsonNode item : items) {
                    mapped.addAll(evaluate(args.get(0), item));
                }
                yield List.of(new JsonNode.ArrayNode(mapped));
            }
            case "has" -> {
                requireArity(fn, args, 1);
                List<JsonNode> kVals = evaluate(args.get(0), input);
                List<JsonNode> out = new ArrayList<>();
                for (JsonNode kv : kVals) {
                    if (input instanceof JsonNode.ObjectNode obj && kv instanceof JsonNode.StringNode s) {
                        out.add(new JsonNode.BooleanNode(obj.members().containsKey(s.value())));
                    } else if (input instanceof JsonNode.ArrayNode arr && kv instanceof JsonNode.NumberNode n) {
                        int idx = (int) n.doubleValue();
                        out.add(new JsonNode.BooleanNode(idx >= 0 && idx < arr.elements().size()));
                    } else {
                        out.add(new JsonNode.BooleanNode(false));
                    }
                }
                yield out;
            }
            case "sort" -> {
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException("sort requires array input");
                }
                List<JsonNode> copy = new ArrayList<>(arr.elements());
                copy.sort(JqEvaluator::compareNodes);
                yield List.of(new JsonNode.ArrayNode(copy));
            }
            case "sort_by" -> {
                requireArity(fn, args, 1);
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException("sort_by requires array input");
                }
                FilterExpr keyExpr = args.get(0);
                List<JsonNode> copy = new ArrayList<>(arr.elements());
                copy.sort((a, b) -> {
                    List<JsonNode> ka = evaluate(keyExpr, a);
                    List<JsonNode> kb = evaluate(keyExpr, b);
                    JsonNode va = ka.isEmpty() ? JsonNode.NullNode.INSTANCE : ka.get(0);
                    JsonNode vb = kb.isEmpty() ? JsonNode.NullNode.INSTANCE : kb.get(0);
                    return compareNodes(va, vb);
                });
                yield List.of(new JsonNode.ArrayNode(copy));
            }
            case "reverse" -> {
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException("reverse requires array input");
                }
                List<JsonNode> copy = new ArrayList<>(arr.elements());
                Collections.reverse(copy);
                yield List.of(new JsonNode.ArrayNode(copy));
            }
            case "unique" -> {
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException("unique requires array input");
                }
                List<JsonNode> sorted = new ArrayList<>(arr.elements());
                sorted.sort(JqEvaluator::compareNodes);
                List<JsonNode> dedup = new ArrayList<>();
                for (JsonNode el : sorted) {
                    if (dedup.isEmpty() || compareNodes(dedup.get(dedup.size() - 1), el) != 0) {
                        dedup.add(el);
                    }
                }
                yield List.of(new JsonNode.ArrayNode(dedup));
            }
            case "add" -> {
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException("add requires array input");
                }
                if (arr.elements().isEmpty()) {
                    yield List.of(JsonNode.NullNode.INSTANCE);
                }
                JsonNode acc = arr.elements().get(0);
                for (int i = 1; i < arr.elements().size(); i++) {
                    acc = addNodes(acc, arr.elements().get(i));
                }
                yield List.of(acc);
            }
            case "min", "max" -> {
                if (!(input instanceof JsonNode.ArrayNode arr)) {
                    throw new JqException(fn + " requires array input");
                }
                if (arr.elements().isEmpty()) {
                    yield List.of(JsonNode.NullNode.INSTANCE);
                }
                JsonNode best = arr.elements().get(0);
                boolean wantMax = "max".equals(fn);
                for (int i = 1; i < arr.elements().size(); i++) {
                    int cmp = compareNodes(arr.elements().get(i), best);
                    if ((wantMax && cmp > 0) || (!wantMax && cmp < 0)) {
                        best = arr.elements().get(i);
                    }
                }
                yield List.of(best);
            }
            case "first" -> {
                if (!(input instanceof JsonNode.ArrayNode arr) || arr.elements().isEmpty()) {
                    yield List.of(JsonNode.NullNode.INSTANCE);
                }
                yield List.of(arr.elements().get(0));
            }
            case "last" -> {
                if (!(input instanceof JsonNode.ArrayNode arr) || arr.elements().isEmpty()) {
                    yield List.of(JsonNode.NullNode.INSTANCE);
                }
                yield List.of(arr.elements().get(arr.elements().size() - 1));
            }
            case "tonumber" -> {
                if (input instanceof JsonNode.NumberNode) {
                    yield List.of(input);
                }
                if (input instanceof JsonNode.StringNode s) {
                    try {
                        double d = Double.parseDouble(s.value().trim());
                        yield List.of(makeNumber(d));
                    } catch (NumberFormatException ex) {
                        throw new JqException("Cannot convert string \"" + s.value() + "\" to number");
                    }
                }
                throw new JqException("tonumber cannot convert " + input.typeName());
            }
            case "tostring" -> {
                if (input instanceof JsonNode.StringNode) {
                    yield List.of(input);
                }
                yield List.of(new JsonNode.StringNode(JsonNode.toCompactJson(input)));
            }
            case "contains" -> {
                requireArity(fn, args, 1);
                List<JsonNode> needles = evaluate(args.get(0), input);
                List<JsonNode> out = new ArrayList<>();
                for (JsonNode nd : needles) {
                    if (input instanceof JsonNode.StringNode hs && nd instanceof JsonNode.StringNode ns) {
                        out.add(new JsonNode.BooleanNode(hs.value().contains(ns.value())));
                    } else {
                        out.add(new JsonNode.BooleanNode(JsonNode.toCompactJson(input).contains(JsonNode.toCompactJson(nd))));
                    }
                }
                yield out;
            }
            default -> throw new JqException("Unknown builtin filter '" + fn + "'");
        };
    }

    private static JsonNode evalLength(JsonNode n) {
        if (n instanceof JsonNode.NullNode) {
            return makeNumber(0);
        }
        if (n instanceof JsonNode.StringNode s) {
            return makeNumber(s.value().codePointCount(0, s.value().length()));
        }
        if (n instanceof JsonNode.ArrayNode a) {
            return makeNumber(a.elements().size());
        }
        if (n instanceof JsonNode.ObjectNode o) {
            return makeNumber(o.members().size());
        }
        if (n instanceof JsonNode.NumberNode num) {
            return makeNumber(Math.abs(num.doubleValue()));
        }
        throw new JqException("boolean has no length");
    }

    public static boolean isTruthy(JsonNode n) {
        if (n instanceof JsonNode.NullNode) {
            return false;
        }
        if (n instanceof JsonNode.BooleanNode b) {
            return b.value();
        }
        return true;
    }

    // Canonical jq total ordering across types: null < false < true < numbers < strings < arrays < objects
    public static int compareNodes(JsonNode a, JsonNode b) {
        int rankA = typeOrderRank(a);
        int rankB = typeOrderRank(b);
        if (rankA != rankB) {
            return Integer.compare(rankA, rankB);
        }
        if (a instanceof JsonNode.NullNode) {
            return 0;
        }
        if (a instanceof JsonNode.BooleanNode ba && b instanceof JsonNode.BooleanNode bb) {
            return Boolean.compare(ba.value(), bb.value());
        }
        if (a instanceof JsonNode.NumberNode na && b instanceof JsonNode.NumberNode nb) {
            return Double.compare(na.doubleValue(), nb.doubleValue());
        }
        if (a instanceof JsonNode.StringNode sa && b instanceof JsonNode.StringNode sb) {
            return sa.value().compareTo(sb.value());
        }
        if (a instanceof JsonNode.ArrayNode aa && b instanceof JsonNode.ArrayNode ab) {
            int min = Math.min(aa.elements().size(), ab.elements().size());
            for (int i = 0; i < min; i++) {
                int c = compareNodes(aa.elements().get(i), ab.elements().get(i));
                if (c != 0) {
                    return c;
                }
            }
            return Integer.compare(aa.elements().size(), ab.elements().size());
        }
        return JsonNode.toCompactJson(a).compareTo(JsonNode.toCompactJson(b));
    }

    private static int typeOrderRank(JsonNode n) {
        if (n instanceof JsonNode.NullNode) {
            return 0;
        }
        if (n instanceof JsonNode.BooleanNode) {
            return 1;
        }
        if (n instanceof JsonNode.NumberNode) {
            return 2;
        }
        if (n instanceof JsonNode.StringNode) {
            return 3;
        }
        if (n instanceof JsonNode.ArrayNode) {
            return 4;
        }
        return 5;
    }

    private static JsonNode.NumberNode makeNumber(double d) {
        if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 9e15) {
            return new JsonNode.NumberNode(Long.toString((long) d), d);
        }
        return new JsonNode.NumberNode(Double.toString(d), d);
    }

    private static void requireArity(String fn, List<FilterExpr> args, int expected) {
        if (args.size() != expected) {
            throw new JqException(fn + "() expects " + expected + " argument(s), got " + args.size());
        }
    }

    public static String formatOutput(JsonNode node, boolean rawStrings, boolean compact) {
        if (rawStrings && node instanceof JsonNode.StringNode s) {
            return s.value();
        }
        if (compact) {
            return JsonNode.toCompactJson(node);
        }
        StringBuilder sb = new StringBuilder();
        prettyWrite(node, 0, sb);
        return sb.toString();
    }

    private static void prettyWrite(JsonNode node, int level, StringBuilder sb) {
        String ind = "  ".repeat(level);
        String childInd = "  ".repeat(level + 1);
        if (node instanceof JsonNode.ObjectNode obj) {
            if (obj.members().isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            int idx = 0;
            int total = obj.members().size();
            for (var e : obj.members().entrySet()) {
                idx++;
                sb.append(childInd);
                JsonNode.writeEscapedString(e.getKey(), sb);
                sb.append(": ");
                prettyWrite(e.getValue(), level + 1, sb);
                if (idx < total) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(ind).append('}');
        } else if (node instanceof JsonNode.ArrayNode arr) {
            if (arr.elements().isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append("[\n");
            for (int i = 0; i < arr.elements().size(); i++) {
                sb.append(childInd);
                prettyWrite(arr.elements().get(i), level + 1, sb);
                if (i < arr.elements().size() - 1) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(ind).append(']');
        } else {
            sb.append(JsonNode.toCompactJson(node));
        }
    }
}
