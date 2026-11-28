## Deserialisation benchmarks

`DeserializerBenchmark` measures the full per-message path from Aeron's buffer to an `Order`. Both variants read the
same FIX order from an off-heap `UnsafeBuffer` at a non-zero offset (as Aeron delivers fragments) and run back to back
in the same session, so the comparison isn't affected by machine state.

Settings: 5 × 2 s warm-up, 8 × 2 s measurement, 2 forks, `-prof gc`. JDK 25.0.4 (Corretto), [machine, e.g. MacBook Pro M2].

| Benchmark | What it does | ns/op (avgt) | B/op | GCs per run | p0.99 (ns) | p0.999 (ns) |
|---|---|---|---|---|---|---|
| `deserializer_baseline` | Copy the fragment into a `byte[]`, wrap it in a `ByteBuffer`, parse with boxed values and an `Optional` chain | 63.6 ± 0.4 | 176 | 386 | 166 | 250 |
| `deserializer_optimized` | Parse in place from the `DirectBuffer` with primitive locals: no copy, no boxing | **52.0 ± 0.6** | **48** | **189** | **84** | **84** |
| Change | | **−18%** | **−73% (3.7× less)** | **−51%** | | |

### What changed

- **No copy on receive.** The fragment handler passes Aeron's buffer, offset and length straight to the engine,
  instead of copying each message into a new `byte[]` and wrapping it. The buffer is only valid inside the
  handler; that's safe here because the engine decodes synchronously.
- **An allocation-free parser.** `DeserializeOrder` reads with `getByte`, keeps parsed values in primitive locals
  instead of boxed `Long`s, and no longer uses an `Optional` chain or a read-only buffer view.

### Summary

- **The only allocation left is the `Order` itself (48 B).** The baseline allocated 176 B per message: the copied
  `byte[61]` (80 B), the `Order` (48 B), and ~48 B of boxing and wrapper objects that the JIT's escape analysis
  couldn't remove. Garbage collections per run halved, from 386 to 189.
- **Average time fell 18%**, from 63.6 ns to 52.0 ns. Copying 61 bytes is cheap; most of the gain comes from the leaner
  parser, and from less GC work.
- **The p99.9 dropped from ~250 ns to ~84 ns** (about 6 timer ticks down to 2), and the drop repeated in every
  measurement iteration. Beyond that (p99.99 and above), results varied widely between iterations of the same code
  (roughly 1–23 µs), which is typical of OS and GC noise on a laptop, so no improvement is claimed there.
- **Next: SBE.** While an `Order` is created per message, allocation can't go below 48 B, so SBE's gain will be in time:
  fixed-offset binary reads instead of text parsing, compared against 52.0 ns.

### A note on percentiles

This machine's timer ticks every ~41.7 ns, so sampled percentiles are rounded to multiples of that (42, 84, 125…),
and operations shorter than one tick read as ≈ 0. Compare changes using the average time and B/op; percentiles show
the shape of the tail, not exact values.