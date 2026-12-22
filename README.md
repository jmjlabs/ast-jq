# ast-jq

Declarative `jq`-compatible JSON query compiler and functional stream pipeline evaluator in Java 25 LTS supporting pipes (`|`), multi-value generators (`,`, `.[]`), slices (`[a:b]`), optional suppression (`?`), null-coalescing (`//`), predicates (`select`), higher-order transforms (`map`, `sort_by`, `unique`, `add`), dynamic object/array constructors, and a TeaVM AOT browser playground.

## System Intention & Functional Specification

`ast-jq` compiles `jq` filter expressions into an immutable sealed Java operator AST and evaluates each stage as a functional stream generator ($1 \to N$ values):

- **9-Level Precedence Expression Compiler:** Parses `|` pipelines, `,` stream concatenations, `//` truthy fallbacks, `or`/`and`/`not` boolean logic, relational comparisons (`==`, `!=`, `<`, `<=`, `>`, `>=`), polymorphic `+` and numeric `- * / %`, negative array indices, string/array slices, and `[...]` / `{...}` collection builders.
- **Generator-Oriented Stream Semantics:** Every filter evaluates `JsonNode -> List<JsonNode>`: `.[]` fans an array out into $N$ individual stream elements, `select(cond)` prunes non-matching elements to $0$, `[ expr ]` collects a sub-stream back into a single `ArrayNode`, and `{ k: (.a, .b) }` produces Cartesian-product object expansions just like C `jq`.
- **Standard Builtin Library & Total Ordering:** Implements `select`, `map`, `keys`, `keys_unsorted`, `values`, `length`, `type`, `has`, `contains`, `sort`, `sort_by`, `reverse`, `unique`, `add`, `min`, `max`, `first`, `last`, `tonumber`, `tostring`, and `empty` over `jq`'s canonical cross-type total order (`null < bool < number < string < array < object`).
- **CLI Flags & TeaVM Browser Compilation:** Supports `-r` (`--raw-output`), `-c` (`--compact-output`), `-n` (`--null-input`), `-e` (`--exit-status`), `--demo`, and TeaVM AOT browser compilation.

## Architecture & Data Flow

```text
  jq Filter String                       JSON Input Document
         |                                        |
         v                                        v
 +-----------------------+              +-----------------------+
 | FilterParser.compile  |              | JsonParser.parse      |
 | (9-Tier Precedence)   |              | (RFC 8259 Sealed AST) |
 +-----------+-----------+              +-----------+-----------+
             |                                      |
             +------------------+-------------------+
                                |
                                v
               +---------------------------------+
               | JqEvaluator.evaluate            |
               | (JsonNode -> List<JsonNode>)    |
               | - Stream Fan-Out (.[] / ,)      |
               | - Cartesian Object/Binary Ops   |
               +----------------+----------------+
                                |
                                v
                  Formatted Output (-r / -c)
```

## Module Responsibilities

| Module / File | Responsibility |
| :--- | :--- |
| `JsonLexer.java` / `JsonParser.java` | Strict RFC 8259 JSON document parser producing immutable `JsonNode` trees. |
| `FilterExpr.java` | Sealed `jq` filter AST (`Identity`, `FieldAccess`, `SliceAccess`, `IteratorAccess`, `Pipe`, `Comma`, `BinaryOp`, `ArrayConstruct`, `ObjectConstruct`, `BuiltinCall`). |
| `FilterParser.java` | Dedicated `jq` query tokenizer and recursive-descent precedence compiler. |
| `JqEvaluator.java` | Functional multi-value stream evaluator, polymorphic `+` merger, cross-type comparator, and CLI formatter. |
| `demo/DemoEngine.java` | Shared pure-Java query compiler/evaluator invoked by `--demo` and TeaVM. |
| `src/teavm/java/.../WebBridge.java` | TeaVM `@JSFunctor` bridge exporting `window.jmjDemoDispatch`. |
| `cli/Main.java` | Command-line entrypoint handling `-r`, `-c`, `-n`, `-e`, and `--demo`. |

## Design Decisions & Trade-offs

- **Multi-Value Stream Model vs. Single-Node Return:** Returning `List<JsonNode>` from every AST node evaluation naturally unifies filtering (`select` returns 0 or 1 item), iteration (`.[]` returns $N$ items), concatenation (`,`), and collection comprehension (`[ expr ]` wraps the returned list) without mutable iterator state.
- **Tighter Pipe Binding Inside Object Constructors:** In `{ user: .profile | .name, active: .ok }`, standard `|` binds looser than `,` at top level, which would otherwise misparse `, active: .ok` as part of the pipe RHS. `parseObjectValueExpr` binds `|` above `,` inside `{...}` value slots so unparenthesized pipelines work naturally inside object literals.

## Time & Space Complexity

*Note: Complexity reflects filter AST size $F$, input JSON node count $V$, and intermediate stream cardinality $S$.*

| Operation | Time Complexity | Space Complexity |
| :--- | :--- | :--- |
| Filter Compilation (`compile`) | $O(F)$ | $O(F)$ filter AST |
| Pipeline Stream Evaluation | $O(F \cdot S)$ | $O(S + V)$ materialized stream slices |
| `sort` / `sort_by` / `unique` ($K$ items) | $O(K \log K)$ comparisons | $O(K)$ |

## Edge Cases Handled

- **Negative Array Indexing & Clamped Slices:** `.[-1]` accesses the last element, and out-of-bounds slices (`[2:99]`, `[-5:2]`) clamp cleanly to `[0..len]` without throwing `IndexOutOfBoundsException`.
- **Optional Error Suppression (`?`):** `.scalar.field?` and `.scalar[]?` yield an empty stream instead of halting pipeline execution.
- **Polymorphic `+` Identity With `null`:** Per `jq` semantics, `null + x` and `x + null` evaluate to `x`, enabling clean accumulator folds in `add` over mixed inputs, while object `+` performs right-biased shallow merging.

## Usage & Verification Commands

```bash
# Compile with strict warnings, run JUnit 5 suite, and package JAR
make lint
make test
make build

# Run self-contained CLI query & aggregation walkthrough
make demo

# Build static GitHub Pages TeaVM playground (./dist)
make build-pages

# Query JSON from stdin or file with raw string output (-r)
printf '{"users":[{"name":"jinto","active":true}]}' | java -jar target/ast-jq.jar -r '.users[] | select(.active) | .name'
```

## Key Engineering Learnings

- **`jq` Truthiness Rules:** Unlike JavaScript or Python where `0`, `""`, and `[]` are falsy, in `jq` *only* `false` and `null` are falsy—`0`, `""`, `[]`, and `{}` are all truthy in `select(...)`, `and`/`or`, and `//`.
- **Cartesian Product Semantics in Binary & Object Expressions:** Evaluating `(.a, .b) + 10` or `{ tag: .tags[] }` across generator sub-expressions requires iterating the cross-product of evaluated left and right streams.
