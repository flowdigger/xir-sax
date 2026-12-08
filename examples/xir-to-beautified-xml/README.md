# Beautified XIR to beautified XML

Run `../../gradlew convert` from this directory in the checkout, or `gradle convert` in a standalone copy. Java 21 is required. The task converts `input.xir` to `build/output.xml`; `expected.xml` shows the result.

Standalone builds require a published `xir-sax` version containing the CLI, or use `gradle -PxirSaxBuild=/path/to/xir-sax convert` with a local checkout.

The Gradle task invokes `XirCli` with `--format beautified` and `--ast-format`. XML indentation is added only to elements without text, leaving mixed content and `xml:space="preserve"` unchanged.
