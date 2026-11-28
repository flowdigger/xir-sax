# XIR Reference Implementation Specification

> **Legacy XIR 0 draft.** This historical document describes the former SAX
> bridge and syntax. It is not the XIR 1 or XIR Events 1 specification and its
> claims about full XDM fidelity do not describe the current implementation.

## Version 0.1 Draft
### XML/SAX ↔ Internal Model ↔XIR Serializer/Parser

## 1. Purpose

This document specifies the first reference implementation ofXIR.

The objective is not to implement a new XML stack.

The objective is to demonstrate thatXIR is a complete, lossless serialization of XDM.

## 2. Scope

The implementation SHALL support:

- XML Documents
- XDM Node Types
- Namespaces
- Comments
- Processing Instructions
- Text Nodes
- Maps
- Arrays
- Typed Atomic Values

## 3. Architecture

XML/SAX → Internal Model → XIR

S-XDM → Internal Model → XML/SAX

Phase 1 canonical model is implementation-defined and MUST preserve supported constructs losslessly.

## 4. Components

###XIR Writer

Converts internal model/events toXIR.

###XIR Reader

ConvertsXIR to internal model/events.

### XML Import Layer

Builds internal model/events from XML using standard SAX/JAXP APIs.

### XML Export Layer

Emits XML using standard SAX/JAXP transformer/serializer pipeline.

### 4.1 Implementation Profiles

#### Core Profile (Required)

- JRE + JAXP/SAX only
- No vendor-specific runtime required
- Lossless support for all constructs in section 2

#### Saxon Profile (Optional)

- Uses Saxon for XDM-native bridges when desired
- May provide tighter alignment with vendor XDM APIs

## 5. Supported XDM Constructs

### Document Node

```lisp
(. ...)
```

### Element Node

```lisp
(book ...)
```

### Text Node

```lisp
"Hello"
```

### Comment Node

```lisp
(! "Comment")
```

### Processing Instruction

```lisp
(?xml-stylesheet
  { href "main.xsl" })
```

### Attributes

```lisp
(customer { id "123" })
```

### Namespaces

```lisp
(book
  { xmlns:m "urn:math" }
  (m:formula))
```

### Maps

```lisp
{ name John age 42 }
```

### Arrays

```lisp
[ A B C ]
```

## 6. Disambiguation Rules

- `(qname ...)` denotes an XML element node.
- `(. ...)` denotes document node.
- `(! "text")` denotes comment node.
- `(?target { ... })` denotes processing instruction node.

Container token classes:

- `{ ... }` is associative payload container.
- `[ ... ]` is sequence payload container.

Therefore:

- `{...}` denotes XDM map value.
- `[...]` denotes XDM sequence/array value.
- `(map ...)` and `(array ...)` remain XML elements unless they come from XPath Functions XML namespace during SAX/XML interop.
- When first child of element is map value, explicit empty attrs block may be used for disambiguation:
  - `(element {} { key value })`

## 6.1 String token rendering and autotyping

- Serializer may render string values without quotes when token is safe and single-word.
- Multi-word and unsafe-token strings remain quoted.
- Autotyping mode:
  - `STRICT_STRING` (default): string lexical booleans/numbers remain string semantics.
  - `PROMOTE`: string lexical booleans/numbers may be emitted as unquoted promoted tokens.

## 6.2 XPath Functions XML namespace bridge

For `http://www.w3.org/2005/xpath-functions` SAX/XML interop:

- `map` -> XIR map value `{...}`
- `array` and `list` -> XIR sequence value `[...]`
- value nodes: `string`, `number`, `boolean` (and optional `null`) map to corresponding XIR scalar rendering rules.

## 7. Parsing Model

Lexer → Parser → AST → Internal Builder

## 8. Namespace Resolution

Namespace scope shall be maintained during parsing and serialization.

## 9. Typed Atomic Values

Initially supported:

- xs:string
- xs:boolean
- xs:integer
- xs:decimal
- xs:double

Future examples:

```lisp
(xs:date "2026-09-06")
(xs:dateTime "2026-09-06T12:00:00")
```

## 10. Roundtrip Test Suite

The following must roundtrip losslessly through internal model:

- Elements
- Attributes
- Namespaces
- Comments
- Processing Instructions
- Maps
- Arrays

## 11. Success Criteria

- XML →XIR works
-XIR → XML works
-XIR roundtrip fidelity proven for required constructs
- Vendor-agnostic XML import/export works
- Namespace handling works
- Maps work
- Arrays work
- Automated tests pass

## 12. Phase 2

- S-XSD
- S-XSLT
- XPath expression syntax
- Function items
- Schema-aware processing
- AI evaluation benchmark
