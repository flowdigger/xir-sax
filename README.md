# xir-sax

[![Build](https://github.com/flowdigger/xir-sax/actions/workflows/ci.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/ci.yml)
[![Release](https://github.com/flowdigger/xir-sax/actions/workflows/release.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/release.yml)
[![Coverage CI](https://github.com/flowdigger/xir-sax/actions/workflows/coverage.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/coverage.yml)
[![CodeQL](https://github.com/flowdigger/xir-sax/actions/workflows/codeql.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/codeql.yml)
[![Dependency Check](https://github.com/flowdigger/xir-sax/actions/workflows/dependency-check.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/dependency-check.yml)
[![SpotBugs Security](https://github.com/flowdigger/xir-sax/actions/workflows/spotbugs-security.yml/badge.svg)](https://github.com/flowdigger/xir-sax/actions/workflows/spotbugs-security.yml)
[![Dependabot](https://img.shields.io/badge/dependabot-enabled-025E8C?logo=dependabot)](https://github.com/flowdigger/xir-sax/security/dependabot)
[![Coverage](https://codecov.io/gh/flowdigger/xir-sax/graph/badge.svg?branch=main)](https://codecov.io/gh/flowdigger/xir-sax?branch=main)
[![Maven Central](https://img.shields.io/maven-central/v/org.flowdigger/xir-sax.svg)](https://search.maven.org/artifact/org.flowdigger/xir-sax)
[![License](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/java-21+-green.svg)](https://www.oracle.com/java/)
[![Gradle](https://img.shields.io/badge/gradle-9.5+-blue.svg)](https://gradle.org/)

Streaming XIR parser, event API, canonical emitter, and SAX adapters. XIR 1
and XIR Events 1 are draft specifications; this implementation targets their
document and core XDM sequence profiles.

## Position in XIR spine

- **Problem solved**: parse and serialize XIR deterministically for build pipelines and tool interoperability.
- **Relation to XIR**: core runtime component for XIR language processing.
- **Why it matters**: enables reproducible observation/derivation tooling without repeated format remapping.

```text
Structured Knowledge -> XIR -> Observation -> Derivation -> Knowledge -> Applications
```

Next repository in reading path: [xir-g4](https://github.com/flowdigger/xir-g4).

## Coordinates

```text
org.flowdigger:xir-sax:<version>
```

## Included APIs

- `Xir1Parser` reads XIR 1 incrementally and emits SAX-independent `XirReceiver`
  events. `XirEventValidator` checks event nesting and namespaces.
- `Xir1Emitter` writes canonical XIR 1 events. Select `XirProfile.DOCUMENT`
  or `XirProfile.XDM` before writing.
- `XirParser` and `XirReader` parse XIR 1 into SAX by default.
  `XirSerializer` serializes SAX documents to XIR 1 by default.
- `XirSaxReceiver` and `XirSaxEmitter` bridge XIR Events and SAX.

## XIR 1 syntax

```xir
(book xmlns:m=urn:math id=b1
  (m:title "XML"))
```

Bare, single-quoted, and double-quoted scalars carry same string value:

```xir
(a value=c)
(a value="c")
(a value='c')
```

Bare element text preserves whitespace, including repeated spaces and line
breaks. Quoted text preserves its contents exactly; whitespace outside quotes
adjacent to quoted text is syntax:

```xir
(element two  spaces)
(element end spaces  )
(element  start space)
(element one
two
three)
(element one (bold two) three)
(element "one " (bold "two") " three")
```

Text around a child form becomes text in the parent. Escaped parentheses are
literal text:

```xir
(element one\(two\)three)
```

Indenting an element block does not change text: matching opening-line
indentation is removed from continuation lines; additional relative indentation
is retained. Quote leading whitespace that must remain exact.

For AST-oriented output, `new Xir1Emitter(writer, XirProfile.DOCUMENT, true,
true)` indents structural nodes and emits safe leaf text without quotes.
Consume this output with `new Xir1Parser(true)`,
`new XirParser(XirParser.SyntaxMode.XIR1, true)`, or
`new XirReader(XirParser.SyntaxMode.XIR1, true)`. This opt-in mode treats
line-break whitespace before structural items and closing parentheses as
formatting; quote significant whitespace. Default parsers remain lossless and
preserve that whitespace as text. The emitter quotes significant text and
syntax-bearing values. With beautification disabled, structural line breaks are
omitted, but literal text may still contain line breaks.

`XirSerializer` also accepts an explicit `structuralIndentation` argument in its
five-argument constructor. This enables structural indentation when the format is
`BEAUTIFIED`. A standard reader sees the added indentation as text; use this
option only when the consumer can safely ignore it. The existing constructors do
not enable structural indentation.

Comments and PI data are opaque character data. Escape parentheses and
backslashes; quotes are ordinary body characters:

```xir
(!this is a \(comment\))
(?process a=b)
(?process \(parenthesized\))
```

XIR preserves comment data containing `--` or ending in `-`, and PI data
containing `?>`. The SAX/XML adapter rejects these values because XML cannot
represent them as comment or PI data; it does not rewrite them.

Document Profile has an implicit document node. Use `(?xdm)` for a sequence:

```xir
(?xdm)
{source=A targets=[B C]}
(book id=b1)
```

Maps and arrays are XIR values, not XML elements. The SAX adapter rejects
values and sequences that cannot be represented as a single XML document;
use the native event API for those values.

## Parse and emit events

```java
try (Reader input = Files.newBufferedReader(Path.of("input.xir"));
     Writer output = Files.newBufferedWriter(Path.of("output.xir"))) {
    XirReceiver emitter = new Xir1Emitter(output, XirProfile.DOCUMENT);
    new Xir1Parser().parse(input, emitter);
}
```

For XDM sequence output, choose `XirProfile.XDM` instead. The caller owns
the streams. The emitter validates event ordering and rejects values that
the XIR 1 core syntax cannot express, including array members containing
multiple items.

## Migrating from XIR 0

Default syntax changed: XIR 1 uses direct `name=value` attributes, omits the
document wrapper in Document Profile, and treats PI data as a string. Existing
XIR 0 callers can opt in to the previous parser and serializer behavior:

```java
XirParser parser = new XirParser(XirParser.SyntaxMode.XIR0);
XirReader reader = new XirReader(XirParser.SyntaxMode.XIR0);
XirSerializer serializer = new XirSerializer(
    writer, XirSerializer.OutputFormat.COMPACT, XirSerializer.SyntaxMode.XIR0);
```

The XIR 0 parser retains its synthetic `xdm:*` SAX bridge. It is not used by
the XIR 1 path. `XirSerializer.SyntaxMode.LEGACY` retains the older serializer
format. XIR 1 does not infer scalar types from lexical values.

## Current limits

- The drafts leave Unicode name grammar and some token boundaries open. This
  implementation accepts ASCII XML-style names and requires escaping or quoting
  structural delimiters. Structured attribute values are rejected.
- Reader byte streams use UTF-8; XIR declarations with other encodings are
  rejected. XIR 1 string escapes quote the next character literally: `\n`
  represents `n`, not a newline.
- XIR 1 core uses string atomics and lexical string map keys. Typed atomics,
  arbitrary XDM member sequences, and an s9api adapter are not implemented.
- Comments reach SAX consumers when a `LexicalHandler` is supplied. XML entity
  spelling and CDATA boundaries are not preserved.

## Command-line conversion

Build the executable library JAR with `./gradlew jar`, then run:

```bash
java -jar build/libs/xir-sax-1.1.1.jar xml-to-xir \
  --input input.xml --output output.xir --format compact
java -jar build/libs/xir-sax-1.1.1.jar xml-to-xir \
  --input input.xml --output formatted.xir --format beautified \
  --ast-format --strip-xml-indentation
java -jar build/libs/xir-sax-1.1.1.jar xir-to-xml \
  --input formatted.xir --output output.xml --format beautified --ast-format
```

Run `java -jar build/libs/xir-sax-1.1.1.jar --help` for syntax. `--input` and
`--output` are required; `--format` accepts `compact` (default) or `beautified`.
Output is UTF-8. Input and output must be different files; failed conversions
leave any existing output unchanged.

Whitespace is preserved by default. `--strip-xml-indentation` opts XML input
into removing whitespace-only text from element-only content, except under
`xml:space="preserve"`. Without a schema this whitespace can be meaningful.
`--ast-format` selects AST-style XIR output or AST-mode XIR input, which treats
structural indentation as syntax. Beautified XIR output requires this flag;
read it with the flag as well. Significant whitespace in AST XIR must be quoted.
XML beautification adds indentation to text-free elements, but leaves mixed
content and `xml:space="preserve"` unchanged. XML beautification therefore adds
whitespace text nodes. Compact output may still contain significant line breaks.

The CLI converts single XML-compatible documents, not arbitrary XDM maps or
sequences. External XML entities and DTDs are disabled. Entity spelling and
CDATA boundaries are not preserved.

See [Gradle conversion examples](examples/README.md) for all four directions
and output formats.

## Run tests

```bash
./gradlew test
```

## Test Coverage

Generate coverage report and enforce current minimum line coverage baseline (>= 0%):

```bash
./gradlew coverage
```

Coverage report outputs:

- XML: `build/reports/jacoco/test/jacocoTestReport.xml`
- HTML: `build/reports/jacoco/test/html/index.html`

CI coverage workflow: `.github/workflows/coverage.yml`

Codecov upload uses GitHub OIDC in CI (`codecov/codecov-action`) and reads `build/reports/jacoco/test/jacocoTestReport.xml`.

## Building

```bash
./gradlew build
```

Required Java version: **21+**

## GitHub Actions

- `ci.yml` runs build and unit tests on push and pull request
- `coverage.yml` runs coverage task, uploads JaCoCo report artifact, uploads coverage to Codecov
- `codeql.yml` runs GitHub CodeQL static analysis
- `dependency-check.yml` runs OWASP Dependency-Check and uploads reports
- `spotbugs-security.yml` runs SpotBugs + FindSecBugs and uploads report
- `release.yml` calls shared reusable workflow for Maven Central publication
- `dependabot.yml` enables weekly updates for Gradle and GitHub Actions

## License

[MIT](LICENSE)
