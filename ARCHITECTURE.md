# Architecture

```mermaid
flowchart LR
    XIR[XIR 1 text] --> Parser[Xir1Parser]
    Parser --> Events[XIR Events]
    Events --> Emitter[Xir1Emitter]
    Emitter --> Output[XIR 1 text]
    Events --> SaxReceiver[XirSaxReceiver]
    SaxReceiver --> SAX[SAX document consumer]
    XML[XML SAX events] --> SaxEmitter[XirSaxEmitter]
    SaxEmitter --> Events
```

`Xir1Parser` emits one outer sequence incrementally. Its event interface has
no SAX or Saxon dependency. `XirEventValidator` checks structural ordering and
namespace bindings. The emitter selects Document or XDM profile before writing,
so it can emit without buffering a complete sequence.

`XirParser` and `XirReader` expose the document-compatible SAX projection.
`XirSerializer` accepts SAX events and emits XIR 1 by default. SAX cannot
represent maps, arrays, arbitrary sequences or atomics losslessly; the XIR 1
adapter rejects those shapes rather than invent XML elements.

Explicit XIR 0 modes retain the earlier parser, serializer and synthetic SAX
bridge for migration. Those paths are separate from XIR 1 event processing.
The optional s9api adapter is not implemented.
