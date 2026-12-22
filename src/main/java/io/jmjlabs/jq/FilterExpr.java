package io.jmjlabs.jq;

import java.util.List;

public sealed interface FilterExpr permits
        FilterExpr.Identity,
        FilterExpr.Literal,
        FilterExpr.FieldAccess,
        FilterExpr.IndexAccess,
        FilterExpr.SliceAccess,
        FilterExpr.IteratorAccess,
        FilterExpr.Pipe,
        FilterExpr.Comma,
        FilterExpr.BinaryOp,
        FilterExpr.NotOp,
        FilterExpr.ArrayConstruct,
        FilterExpr.ObjectConstruct,
        FilterExpr.BuiltinCall {

    record Identity() implements FilterExpr {}

    record Literal(JsonNode value) implements FilterExpr {}

    record FieldAccess(String field, boolean optional) implements FilterExpr {}

    record IndexAccess(int index, boolean optional) implements FilterExpr {}

    record SliceAccess(Integer start, Integer end, boolean optional) implements FilterExpr {}

    record IteratorAccess(boolean optional) implements FilterExpr {}

    record Pipe(FilterExpr left, FilterExpr right) implements FilterExpr {}

    record Comma(FilterExpr left, FilterExpr right) implements FilterExpr {}

    record BinaryOp(String op, FilterExpr left, FilterExpr right) implements FilterExpr {}

    record NotOp(FilterExpr inner) implements FilterExpr {}

    record ArrayConstruct(FilterExpr elementGenerator) implements FilterExpr {}

    record ObjectEntry(FilterExpr keyExpr, FilterExpr valueExpr) {}

    record ObjectConstruct(List<ObjectEntry> entries) implements FilterExpr {}

    record BuiltinCall(String name, List<FilterExpr> args) implements FilterExpr {}

    static String describeAst(FilterExpr expr) {
        StringBuilder sb = new StringBuilder();
        describeRec(expr, "", true, sb);
        return sb.toString().trim();
    }

    private static void describeRec(FilterExpr e, String prefix, boolean isLast, StringBuilder sb) {
        String conn = prefix.isEmpty() ? "" : (isLast ? "└── " : "├── ");
        String childPref = prefix + (prefix.isEmpty() ? "" : (isLast ? "    " : "│   "));

        if (e instanceof Identity) {
            sb.append(prefix).append(conn).append("Identity(.)\n");
        } else if (e instanceof Literal lit) {
            sb.append(prefix).append(conn).append("Literal(").append(JsonNode.toCompactJson(lit.value())).append(")\n");
        } else if (e instanceof FieldAccess f) {
            sb.append(prefix).append(conn).append("Field(.").append(f.field()).append(f.optional() ? "?" : "").append(")\n");
        } else if (e instanceof IndexAccess idx) {
            sb.append(prefix).append(conn).append("Index([").append(idx.index()).append("])").append("\n");
        } else if (e instanceof SliceAccess sl) {
            sb.append(prefix).append(conn).append("Slice([").append(sl.start() == null ? "" : sl.start())
                    .append(":").append(sl.end() == null ? "" : sl.end()).append("])\n");
        } else if (e instanceof IteratorAccess it) {
            sb.append(prefix).append(conn).append("Iterate([]").append(it.optional() ? "?" : "").append(")\n");
        } else if (e instanceof Pipe p) {
            sb.append(prefix).append(conn).append("Pipe(|)\n");
            describeRec(p.left(), childPref, false, sb);
            describeRec(p.right(), childPref, true, sb);
        } else if (e instanceof Comma c) {
            sb.append(prefix).append(conn).append("Comma(,)\n");
            describeRec(c.left(), childPref, false, sb);
            describeRec(c.right(), childPref, true, sb);
        } else if (e instanceof BinaryOp b) {
            sb.append(prefix).append(conn).append("BinaryOp(").append(b.op()).append(")\n");
            describeRec(b.left(), childPref, false, sb);
            describeRec(b.right(), childPref, true, sb);
        } else if (e instanceof NotOp n) {
            sb.append(prefix).append(conn).append("Not\n");
            describeRec(n.inner(), childPref, true, sb);
        } else if (e instanceof ArrayConstruct ac) {
            sb.append(prefix).append(conn).append("ArrayConstruct([...])\n");
            if (ac.elementGenerator() != null) {
                describeRec(ac.elementGenerator(), childPref, true, sb);
            }
        } else if (e instanceof ObjectConstruct oc) {
            sb.append(prefix).append(conn).append("ObjectConstruct({").append(oc.entries().size()).append(" fields})\n");
            for (int i = 0; i < oc.entries().size(); i++) {
                ObjectEntry oe = oc.entries().get(i);
                describeRec(oe.valueExpr(), childPref, i == oc.entries().size() - 1, sb);
            }
        } else if (e instanceof BuiltinCall bc) {
            sb.append(prefix).append(conn).append("Builtin(").append(bc.name()).append(")\n");
            for (int i = 0; i < bc.args().size(); i++) {
                describeRec(bc.args().get(i), childPref, i == bc.args().size() - 1, sb);
            }
        }
    }
}
