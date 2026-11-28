package ajt.bench.deserializer;

import ajt.order.Order;
import ajt.serialization.impl.CustomDeserializeOrder;
import org.agrona.concurrent.UnsafeBuffer;
import org.openjdk.jmh.annotations.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Cost of turning one wire message into an Order. Returns the Order so the JIT can't
 * remove the work. The Order allocation itself (~32-48 B) is a floor in every variant.
 */
@BenchmarkMode({Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 8, time = 2)
@Fork(2)
@State(Scope.Thread)
public class DecoderBenchmark {

    private static final byte[] FIX_ORDER =
            "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=1|38=150000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);

    private final CustomDeserializeOrder fix = new CustomDeserializeOrder();
    private ByteBuffer fixBuffer;
    private UnsafeBuffer fixUnsafeBuffer;
    private static final int OFFSET = 64;

    @Setup(Level.Trial)
    public void setUp() {
        fixUnsafeBuffer = new UnsafeBuffer(ByteBuffer.allocateDirect(256));
        fixUnsafeBuffer.putBytes(OFFSET, FIX_ORDER);
        fixBuffer = ByteBuffer.wrap(FIX_ORDER);
    }

    @Benchmark
    public Order fixDecode() {
        // the current decoder takes a read-only view, so the same buffer can be reused
        return fix.deserialize(fixUnsafeBuffer, OFFSET, FIX_ORDER.length);
    }
}
