package ajt.bench.deserializer;

import ajt.common.enums.Side;
import ajt.order.Order;
import ajt.serialization.Deserializer;
import ajt.serialization.SBESerializer;
import ajt.serialization.impl.initial.CustomDeserializeOrder;
import ajt.serialization.impl.refined.DeserializeOrder;
import ajt.serialization.impl.sbe.SBEOrderDeserializer;
import ajt.serialization.impl.sbe.SBEOrderSerializer;
import org.agrona.concurrent.UnsafeBuffer;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Cost of turning one direct buffer into a ByteBuffer, as done in the EngineConsumerAgent handler.
 * Returns the Order so the JIT can't remove the work.
 * The Order allocation itself (~32-48 B) is a floor in every variant.
 */
@BenchmarkMode({Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 8, time = 2)
@Fork(value = 2, jvmArgsAppend = {
        "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
        "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED"})
@State(Scope.Thread)
public class DeserializerBenchmark {

    private final Deserializer<Order> initialDeserializer = new CustomDeserializeOrder();
    private final Deserializer<Order> optimizedDeserializer = new DeserializeOrder();
    private final Deserializer<Order> sbeDeserializer = new SBEOrderDeserializer();
    private final SBESerializer<Order> sbeSerializer = new SBEOrderSerializer();
    private UnsafeBuffer aeronBuffer;
    private UnsafeBuffer sbeBuffer;

    private static final Order order = new Order(1L, 1, Side.BUY, 10853L, 150_0000L);
    private static final byte[] FIX_ORDER =
            "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=1|38=150000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);
    private static final int OFFSET = 64;   // fragments don't start at 0 in a term buffer


    @Setup(Level.Trial)
    public void setUp() {
        aeronBuffer = new UnsafeBuffer(ByteBuffer.allocateDirect(256));
        sbeBuffer = new UnsafeBuffer(ByteBuffer.allocateDirect(128));
        aeronBuffer.putBytes(OFFSET, FIX_ORDER);
        sbeSerializer.serialize(order, sbeBuffer, OFFSET);

    }

    /** Today's full per-message path: copy & wrap to ByteBuffer, decode with boxing. */
    @Benchmark
    public Order deserializer_baseline() {
        return initialDeserializer.deserialize(aeronBuffer, OFFSET, FIX_ORDER.length);
    }

    /** Today's full per-message path: parse and decode without allocation or copy. */
    @Benchmark
    public Order deserializer_optimized() {
        return optimizedDeserializer.deserialize(aeronBuffer, OFFSET, FIX_ORDER.length);
    }

    /** Today's full per-message path: parse and decode without allocation or copy. */
    @Benchmark
    public Order deserializer_sbe() {
        return sbeDeserializer.deserialize(sbeBuffer, OFFSET, 37);
    }

}
