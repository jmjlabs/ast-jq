package io.jmjlabs.jq.cli;

import io.jmjlabs.jq.FilterExpr;
import io.jmjlabs.jq.FilterParser;
import io.jmjlabs.jq.JqEvaluator;
import io.jmjlabs.jq.JqException;
import io.jmjlabs.jq.JsonNode;
import io.jmjlabs.jq.JsonParser;
import io.jmjlabs.jq.JsonSyntaxException;
import io.jmjlabs.jq.demo.DemoEngine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        boolean rawOutput = false;
        boolean compactOutput = false;
        boolean nullInput = false;
        boolean exitStatus = false;
        List<String> positional = new ArrayList<>();

        for (String a : args) {
            switch (a) {
                case "--demo", "-demo" -> {
                    System.out.print(DemoEngine.runCliDemo());
                    return;
                }
                case "-r", "--raw-output" -> rawOutput = true;
                case "-c", "--compact-output" -> compactOutput = true;
                case "-n", "--null-input" -> nullInput = true;
                case "-e", "--exit-status" -> exitStatus = true;
                default -> {
                    if (a.startsWith("-")) {
                        System.err.println("ast-jq: unknown option " + a);
                        System.exit(2);
                    }
                    positional.add(a);
                }
            }
        }

        String filterStr = positional.isEmpty() ? "." : positional.get(0);
        String filePath = positional.size() >= 2 ? positional.get(1) : null;

        try {
            FilterExpr compiled = FilterParser.compile(filterStr);
            JsonNode doc;
            if (nullInput) {
                doc = JsonNode.NullNode.INSTANCE;
            } else {
                String raw = filePath != null
                        ? Files.readString(Path.of(filePath), StandardCharsets.UTF_8)
                        : new String(System.in.readAllBytes(), StandardCharsets.UTF_8);
                doc = JsonParser.parse(raw);
            }

            List<JsonNode> out = JqEvaluator.evaluate(compiled, doc);
            for (JsonNode n : out) {
                System.out.println(JqEvaluator.formatOutput(n, rawOutput, compactOutput));
            }

            if (exitStatus) {
                boolean lastTruthy = !out.isEmpty() && JqEvaluator.isTruthy(out.get(out.size() - 1));
                if (!lastTruthy) {
                    System.exit(1);
                }
            }
        } catch (JqException | JsonSyntaxException ex) {
            System.err.println("ast-jq: " + ex.getMessage());
            System.exit(3);
        } catch (IOException ex) {
            System.err.println("ast-jq: I/O error: " + ex.getMessage());
            System.exit(2);
        }
    }
}
