package ajt.aeron.infrastructure;

import ajt.order.Order;
import ajt.serialization.SBESerializer;
import io.aeron.Publication;
import org.agrona.concurrent.IdleStrategy;
import org.agrona.concurrent.UnsafeBuffer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class AeronPayloadPublisher {

    private final Publication publication;
    private final IdleStrategy idleStrategy;
    private final SBESerializer<Order> serializer;

    public AeronPayloadPublisher(Publication publication, IdleStrategy idleStrategy, SBESerializer<Order> serializer) {
        this.publication = Objects.requireNonNull(publication, "publication");
        this.idleStrategy = Objects.requireNonNull(idleStrategy, "idleStrategy");
        this.serializer = Objects.requireNonNull(serializer, "serializer");
    }

    public void waitUntilConnected() {
        while (!publication.isConnected()) {
            idleStrategy.idle();
        }
    }

    public void publishString(String input) {
        Objects.requireNonNull(input, "input");
        publishBytes(input.getBytes(StandardCharsets.UTF_8));
    }

    public void publishOrder(Order order) {
        Objects.requireNonNull(order, "order");
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocateDirect(64));
        int length = serializer.serialize(order, buffer, 0);   // SbeOrderEncoder
        publish(buffer, 0, length);
    }

    public void publishBytes(byte[] payload) {
        Objects.requireNonNull(payload, "fixOrder");
        UnsafeBuffer directBuffer = new UnsafeBuffer(payload);
        publish(directBuffer);
    }

    private void publish(UnsafeBuffer directBuffer) {
        this.publish(directBuffer, 0, directBuffer.capacity());
    }

    private void publish(UnsafeBuffer directBuffer, int offset, int length) {
        long result;
        while ((result = publication.offer(directBuffer, offset, length)) < 0) {
            if (result == Publication.CLOSED || result == Publication.MAX_POSITION_EXCEEDED) {
                throw new IllegalStateException("Publication unusable: " + result);
            }
            idleStrategy.idle();      // NOT_CONNECTED, BACK_PRESSURED, ADMIN_ACTION: retry
        }
    }
}

