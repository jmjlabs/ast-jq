package io.jmjlabs.jq;

public final class JsonSyntaxException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int line;
    private final int column;
    private final int offset;

    public JsonSyntaxException(String message, int line, int column, int offset) {
        super(message + " at line " + line + ", column " + column + " (offset " + offset + ")");
        this.line = line;
        this.column = column;
        this.offset = offset;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }

    public int offset() {
        return offset;
    }
}
