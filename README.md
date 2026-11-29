# trading-demo

A single-instrument limit-order matching engine in Java. Orders arrive over [Aeron](https://github.com/real-logic/aeron)
as [SBE](https://github.com/real-logic/simple-binary-encoding)-encoded binary messages, are decoded in place without
copying, pass pre-trade validation and risk checks, and are matched by price-time priority.

The project is a vehicle for low-latency Java techniques, and every hot-path change is measured with JMH
rather than assumed. Headline result: replacing a FIX text parser with zero-copy SBE decoding cut per-order decode
time from **63.3 ns to 5.2 ns (12×)** and allocation from **176 B to 48 B per order**
(see [Performance](#performance)).

## Key Features

1. **Aeron IPC transport.** Orders are published to an Aeron stream; the engine consumes them on a dedicated
   agent thread (`AgentRunner` with a configurable idle strategy).
2. **SBE wire format.** Orders are 37-byte binary `NewOrderSingle` messages, decoded with SBE flyweights directly
   from Aeron's buffer: no copy and no parsing.
3. **Validation and pre-trade risk.** Field checks, duplicate client order ID rejection and order size limits,
   composed through a `CompositeValidator`.
4. **Price-time priority matching.** Orders fill against the best opposite price level, earliest order first, with
   partial fills; any remainder rests on the book.
5. **Fixed-point prices.** Prices are `long`s scaled by 10,000, so comparisons and price-level keys are exact.
6. **Benchmarked hot path.** JMH benchmarks for the matcher and the deserialisers, with a results log of every change.

## Project Structure

```text
trading-demo/
    src/main/resources/sbe/   SBE message schema (order-schema.xml)
    src/main/java/ajt/
        aeron/          agents and infrastructure for Aeron messaging
        app/            creates the matching engine using the config
        common/         enums, exceptions, custom extensions, groupings
        config/         custom configuration
        engine/         matching engine
        events/         trade event sinks
        matcher/        price-time matcher
        order/          order and order book definitions
        serialization/  DirectBuffer ◄─► Order (SBE and FIX text codecs)
        validation/     order, duplicate-ID and risk validation
    src/test/java/ajt/
        bench/          JMH benchmarks and results log
    target/generated-sources/sbe/   SBE codecs, generated at build time (not committed)
```

## Project Flow Diagram

```text
Publisher ──SBE NewOrderSingle──► Aeron IPC (stream 1)
                                      │
                                      ▼
                     EngineConsumerAgent (fragment handler, no copy)
                                      │  DirectBuffer, offset, length
                                      ▼
                                MatchingEngine ─► SbeOrderDecoder ─► Validate (order, duplicate ID, risk) ─► PriceTimeMatcher ─► OrderBook
                                                                                                                     │
                                                                                                                     ▼
                                                                                                      EventSink (accept / fill / rest)
```

## Wire format

Messages are defined in [`src/main/resources/sbe/orderSchema.xml`](src/main/resources/sbe/orderSchema.xml) and
the Java codecs are generated at build time by `SbeTool`.

### NewOrderSingle (template id 1): 37 bytes

| Offset | Size | Field | Type | FIX tag | Notes |
|---|---|---|---|---|---|
| 0 | 8 | message header | 4 × `uint16` | | blockLength, templateId, schemaId, version |
| 8 | 8 | `clOrdId` | `int64` | 11 (ClOrdID) | client-assigned order id |
| 16 | 8 | `price` | `int64` | 44 (Price) | fixed-point, real price × 10,000 |
| 24 | 8 | `orderQty` | `int64` | 38 (OrderQty) | |
| 32 | 4 | `instrumentId` | `int32` | 55 (Symbol) | numeric id instead of a symbol string |
| 36 | 1 | `side` | `uint8` enum | 54 (Side) | 1 = BUY, 2 = SELL |

Design choices:
- **Field ids mirror FIX tag numbers**, so the schema reads naturally to anyone who knows FIX.
- **8-byte fields come first**, so every field is naturally aligned within the message.
- **Little-endian**, matching x86 and ARM, so reads need no byte swapping.
- **The decoder validates before reading fields:** schema id, template id and length are checked against the
  header, so bytes that aren't a `NewOrderSingle` (for example FIX text) are rejected instead of being misread
  as an order.

The FIX text decoder (`DeserializeOrder`) is kept for comparison benchmarks and tests. In a production design it
would sit in a gateway at the edge, translating FIX clients' messages into SBE once, so the engine only ever handles
fixed-layout binary.

## Performance

All figures from JMH (5 × 2 s warm-up, 8 × 2 s measurement, 2 forks, `-prof gc`) on JDK 25.0.4,
[machine, e.g. MacBook Pro M2]. Full method, settings and results log:
[`src/test/java/ajt/bench/README.md`](src/test/java/ajt/bench/README.md).

### Deserialisation: Aeron buffer → `Order`

| Variant | ns/op (avgt) | B/op |
|---|---|---|
| FIX text: copy into `byte[]`, boxed values, `Optional` chain (original) | 63.3 ± 0.3 | 176 |
| FIX text: parsed in place, primitive locals | 49.3 ± 1.6 | 48 |
| **SBE flyweight, in place** | **5.2 ± 0.3** | **48** |

- The remaining 48 B per order is the `Order` object itself.
- Removing the copy and boxing saved 22% of the time and 73% of the allocation. SBE then removed parsing entirely,
  a further 9.5×.

### Matching: `PriceTimeMatcher.match`

About 30–40 ns per `match` call against a book with 100–1,000 background price levels (no-op event sink).
See the bench README for the full table.

### Measuring honestly

- Every change is measured against a baseline in the same session; changes inside the error margin are recorded
  as "no measurable change", and reverted if they don't help (see the `peekBest` entries in the results log).
- On this machine the timer ticks every ~41.7 ns, so sampled percentiles are rounded to that, and sub-tick
  operations read as ≈ 0. Comparisons use the average time and bytes allocated per operation.

## Design notes

- **Single-threaded engine.** One agent thread owns the order books, so the hot path needs no locks. Decoders
  reuse their flyweights between messages, so each instance belongs to one thread.
- **Zero-copy receive.** Aeron's buffer is only valid inside the fragment handler. The engine decodes synchronously
  within the handler, so no copy is needed; anything queued for later would have to copy first.
- **Orders fit in one fragment.** A 37-byte message is far below the MTU, so fragments never need reassembling.
  Larger messages would need a `FragmentAssembler`.
- **Allocation discipline.** The decode path allocates only the `Order`; the benchmarks track bytes per operation
  for every change.

## Known limitations and planned work

**Error handling**
- Orders that fail validation, and messages the decoder rejects (wrong schema or template, truncated, unknown
  side), are currently dropped. Planned: an SBE `ExecutionReport` reject with a reason.
- Duplicate client order IDs are only detected when an order rests on the book, after matching.
  Planned: check before matching and reject.

**Scope**
- One instrument and limit orders only. Orders for an unknown instrument are dropped.
  Planned: multiple instruments and order-type validation.

**Performance**
- Remove the per-message `Order` allocation (pass decoded fields straight to the matcher, or reuse `Order`
  objects) to reach 0 B per order.
- Encode outgoing messages straight into Aeron's log buffer with `tryClaim`, for zero-copy sends.

**Other**
- Publish events to Aeron as SBE `ExecutionReport`s (currently logged), an end-to-end test, and a GitHub
  Actions workflow.

## Assumptions

- Limit orders only. Other order types (for example market, IOC, FOK) are not supported yet.
- Built for one instrument; multiple instruments are planned.
- Client order IDs are unique across the whole session. Duplicates are rejected by `DuplicateOrderIdValidator`,
  which keeps a set of every ID received. Multiple instruments will need this revisited (global versus
  per-instrument IDs).

## Build & Run

### Prerequisites
- Java 25
- Maven 3.9+

### JVM flags
Aeron and Agrona use `Unsafe` and NIO internals for direct memory access. On recent JDKs every JVM that runs
Aeron code needs:

```text
--add-opens=java.base/sun.nio.ch=ALL-UNNAMED
--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED
```

These are already set for tests (Surefire/Failsafe `argLine`), for `mvn exec:java` (`.mvn/jvm.config`), and for
the benchmarks (`@Fork(jvmArgsAppend = …)`).

### Build
```bash
mvn clean compile
```
The `generate-sources` phase runs `SbeTool` on the schema and writes the codecs to
`target/generated-sources/sbe`. In IntelliJ, reload the Maven project after the first build so that folder is
picked up as a source root.

### Run Tests
```bash
mvn test
```

### Run Benchmarks
See [`src/test/java/ajt/bench/README.md`](src/test/java/ajt/bench/README.md).

### Run Main (Maven)
```bash
mvn exec:java
```
`exec:java` runs inside Maven's own JVM, so the JVM flags come from `.mvn/jvm.config`.

### Run Main (IntelliJ)
1. Open `ajt.Main`
2. Create or use an Application run configuration for `ajt.Main`
3. Add both JVM flags above as VM options
4. Run

### Notes
- The app uses Aeron IPC (`aeron:ipc`) and starts an embedded MediaDriver.
- `Main` publishes an SBE-encoded `NewOrderSingle`, which `EngineConsumerAgent` consumes and passes to the engine.