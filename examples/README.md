# Gradle conversion examples

Each directory is an independent Gradle application invoking the shared
`org.flowdigger.xir.cli.XirCli` entry point:

| Project | Input | Output |
| --- | --- | --- |
| `xml-to-compact-xir` | formatted XML | compact XIR |
| `xml-to-beautified-xir` | formatted XML | beautified XIR |
| `xir-to-compact-xml` | beautified XIR | compact XML |
| `xir-to-beautified-xml` | beautified XIR | beautified XML |

With Java 21 installed, run from the repository root:

```sh
./gradlew -p examples/xml-to-beautified-xir convert
```

Replace the project name to run another example. Output goes to the project's
`build/output.xir` or `build/output.xml`; checked-in `expected` files illustrate
the sample result. Each directory can also be copied independently and run with
Gradle 9.5+ using `gradle convert`. Builds use `org.flowdigger:xir-sax:1.1.1`
from Maven Central when available; inside this checkout, an included build
substitutes the local library. A standalone copy requires a published version
containing the CLI; update the dependency version if necessary. Before
publication, point a standalone copy to an `xir-sax` checkout instead:

```sh
gradle -PxirSaxBuild=/path/to/xir-sax convert
```

The local `xir-sax` build also needs its sibling `flowdigger-gradle` checkout.

XML examples pass `--strip-xml-indentation` to remove whitespace-only text between child elements only when
the parent has no other text and `xml:space="preserve"` is not in effect.
They retain whitespace-only leaves and mixed content. Without a schema, even
whitespace between child elements may be meaningful; use a schema-aware
policy or preserve all whitespace if this convention does not fit the input.
External DTDs and entities are disabled.

All examples pass `--ast-format`: line-break indentation
between structural items is ignored, while significant whitespace must be
quoted. Default XIR parsing preserves that whitespace instead. XIR-to-XML
accepts a single XML-compatible document, not arbitrary XDM maps or arrays.
Beautified XML adds indentation only to text-free elements, avoiding changes
to mixed content; indenting XML is itself a whitespace-changing operation
for element-only content. Compact output omits formatting line breaks, but
line breaks inside significant text remain. XML entity spelling and CDATA
boundaries are not preserved, and XML output details can vary by JAXP provider.
