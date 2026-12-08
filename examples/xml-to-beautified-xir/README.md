# Formatted XML to beautified XIR

Run `../../gradlew convert` from this directory in the checkout, or `gradle convert` in a standalone copy. Java 21 is required. The task converts `input.xml` to `build/output.xir`; `expected.xir` shows the result.

Standalone builds require published `xir-sax` 1.1.1, or use `gradle -PxirSaxBuild=/path/to/xir-sax convert` with a local checkout.

`Convert.java` removes element-only indentation and uses `XirSaxEmitter` with beautified `Xir1Emitter` AST formatting. Read the result with AST parsing mode. Whitespace-only leaves, mixed content, and `xml:space="preserve"` remain significant. Without a schema, whitespace between child elements can be ambiguous.
