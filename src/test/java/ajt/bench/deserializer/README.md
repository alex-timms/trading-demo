## Deserialisation benchmarks

`DeserializerBenchmark` measures the full per-message path from Aeron's buffer to an `Order`. All three variants
read the same order from an off-heap `UnsafeBuffer` at a non-zero offset (as Aeron delivers fragments) and ran back to
back in one session.

Settings: 5 × 2 s warm-up, 8 × 2 s measurement, 2 forks, `-prof gc`. JDK 25.0.4 (Corretto), [machine, e.g. MacBook Pro M2].

| Benchmark | What it does | ns/op (avgt) | B/op | p0.99 (ns) | p0.999 (ns) |
|---|---|---|---|---|---|
| `deserializer_baseline` | Copy the fragment into a `byte[]`, wrap it in a `ByteBuffer`, parse FIX text with boxed values and an `Optional` chain | 63.3 ± 0.3 | 176 | 209 | 625 |
| `deserializer_optimized` | Parse FIX text in place from the `DirectBuffer` with primitive locals: no copy, no boxing | 49.3 ± 1.6 | 48 | 84 | 125 |
| `deserializer_sbe` | Read an SBE `NewOrderSingle` in place with the generated flyweight decoder: fixed-offset binary reads, no parsing | **5.2 ± 0.3** | **48** | ≤ 42 | ≤ 42 |

### What changed

1. **No copy on receive.** The fragment handler passes Aeron's buffer, offset and length straight to the engine.
   The buffer is only valid inside the handler; that's safe here because the engine decodes synchronously.
2. **An allocation-free FIX parser.** Reads with `getByte`, keeps parsed values in primitive locals, and drops the
   `Optional` chain and read-only buffer view.
3. **SBE instead of FIX text.** Orders arrive as a 37-byte binary `NewOrderSingle` (8-byte header + 29-byte body)
   defined in `src/main/resources/sbe/order-schema.xml`, instead of ~60 bytes of text. Field ids mirror the FIX
   tag numbers, and 8-byte fields come first so every field is naturally aligned.

### Summary

- **Decode time: 63.3 ns → 5.2 ns (12× faster).** The leaner FIX parser saved 22%; SBE removed parsing entirely,
  a further 9.5×, because every field is read at a fixed offset with no scanning, digit conversion or branching
  on delimiters.
- **Allocation: 176 B → 48 B per order (3.7× less).** The only allocation left is the `Order` itself. The baseline
  also allocated the copied `byte[61]` (80 B) and ~48 B of boxing and wrapper objects that the JIT's escape
  analysis couldn't remove.
- **GC count per run rose for SBE (887).** That's not a regression: garbage per order is the same 48 B, but SBE
  decodes ~10× more orders per second.
- **Tail latency improves in the same order** (baseline > optimised FIX > SBE) on every run, but the exact
  percentile values vary between runs on a laptop, so they're indicative only.
- **Next step.** At 5 ns, creating the `Order` is now a large share of the cost. Passing decoded fields straight to
  the matcher, or reusing `Order` objects, would take allocation to 0 B per order.

### A note on percentiles

This machine's timer ticks every ~41.7 ns, so sampled percentiles are rounded to multiples of that (42, 84, 125…),
and operations shorter than one tick read as ≈ 0. SBE's decode sits below one tick, so its percentiles only show
"under ~42 ns". Compare changes using the average time and B/op.