## Deserialisation baseline (before SBE)

Measured before the zero-copy and SBE changes, using the same JMH settings as `MatcherBenchmark`
(5 × 2 s warm-up, 8 × 2 s measurement, 2 forks, `-prof gc`). Machine: [e.g. MacBook Pro M2, JDK 25].

| Benchmark | What it measures | ns/op (avgt) | B/op | p0.99 (ns) | p0.999 (ns) |
|---|---|---|---|---|---|
| `DecoderBenchmark.fixDecode` | Parse one FIX text order from a `ByteBuffer` | 58.2 ± 0.3 | 168 | 167 | 250 |
| `HandlerBenchmark.copyAndWrap` | Copy the fragment out of an off-heap buffer into a `byte[]` and wrap it, as `EngineConsumerAgent` does | 7.7 ± 0.4 | 136 | 42 | 83 |
| `HandlerBenchmark.copyWrapAndDecode` | The full per-message path today: copy, wrap, decode | 59.9 ± 0.3 | 248 | 125 | 208 |

### Summary

- **Decoding dominates the time; allocation is the bigger problem.** Copying and wrapping the message adds only ~1.7 ns
  to the full path, but the path allocates 248 B per order, which drove over 500 young-generation GCs per run.
- **Where the bytes go.** Copy + wrap allocates 136 B: the `byte[61]` (80 B) plus a `HeapByteBuffer` (56 B).
  In the full path, the JIT's escape analysis removes the wrapping buffer but not the array, so the total is
  168 B (decode) + 80 B = 248 B. The decode's 168 B comes from the `Optional` chain, boxed `Long`s, the
  read-only buffer view, and the `Order` itself (~48 B, which every version keeps).
- **Next steps.** Decoding straight from Aeron's `DirectBuffer` with primitive locals removes the copy and
  most of the decode garbage. SBE then replaces text parsing with fixed-offset reads. Target: the `Order` alone
  (~48 B/op), about a 5× reduction in allocation per message.
- **A note on percentiles.** This machine's timer ticks every ~41.7 ns, so sampled percentiles are rounded
  to multiples of that (42, 83, 125…), and sub-tick operations read as ≈ 0. Compare changes using the average
  time and B/op; treat percentiles below ~p0.999 as indicative only.