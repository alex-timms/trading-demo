package ajt.serialization;

import ajt.common.enums.Side;
import ajt.common.exceptions.IncompleteOrderDefinitionException;
import ajt.order.Order;
import ajt.serialization.impl.SBEOrderDeserializer;
import ajt.serialization.impl.SBEOrderSerializer;
import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

public class SBEDeserializerTest {

    private UnsafeBuffer aeronBuffer;
    private static final int OFFSET = 64;

    Deserializer<Order> deserializer = new SBEOrderDeserializer();
    SBESerializer<Order> serializer = new SBEOrderSerializer();


    private UnsafeBuffer prepPayload(byte[] payload) {
        aeronBuffer = new UnsafeBuffer(ByteBuffer.allocateDirect(256));
        aeronBuffer.putBytes(OFFSET, payload);
        return aeronBuffer;
    }

    @Test
    void testDeserialization() {
        // given
        Order output = new Order(1L, 1, Side.BUY, 10853L, 1_500_000L);
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocateDirect(128));
        int length = serializer.serialize(output, buffer, OFFSET);   // SbeOrderEncoder

        // when
        var result = deserializer.deserialize(buffer, OFFSET, length);

        // then
        assertThat(result.orderId).isEqualTo(output.orderId);
        assertThat(result.instrumentId).isEqualTo(output.instrumentId);
        assertThat(result.side).isEqualTo(output.side);
        assertThat(result.price).isEqualTo(output.price);
        assertThat(result.leavesQty()).isEqualTo(output.leavesQty());
    }

    @Test
    void testDeserialization_NoneSBEPayload_Throws() {
        // given
        byte[] input = "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=1|38=1500000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);
        var payload = prepPayload(input);

        // when / then
        assertThatThrownBy(() -> deserializer.deserialize(payload, OFFSET, input.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unexpected schemaId: 11864");
    }

}
