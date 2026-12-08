# Beautified XIR to beautified XML

Run `../../gradlew convert` from this directory in the checkout, or `gradle convert` in a standalone copy. Java 21 is required. The task converts `input.xir` to `build/output.xml`; `expected.xml` shows the result.

Standalone builds require published `xir-sax` 1.1.1, or use `gradle -PxirSaxBuild=/path/to/xir-sax convert` with a local checkout.

`Convert.java` uses `XirReader` in AST mode and adds indentation only to elements without text, leaving mixed content and `xml:space="preserve"` unchanged.
