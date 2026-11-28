package ajt.serialization;

import ajt.common.exceptions.IncompleteOrderDefinitionException;
import ajt.common.enums.Side;
import ajt.order.Order;
import ajt.serialization.impl.CustomDeserializeOrder;
import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;

public class DeserializeOrderTest {

    private UnsafeBuffer aeronBuffer;
    private static final int OFFSET = 64;

    Deserializer<Order> deserializer = new CustomDeserializeOrder();


    private UnsafeBuffer prepPayload(byte[] payload) {
        aeronBuffer = new UnsafeBuffer(ByteBuffer.allocateDirect(256));
        aeronBuffer.putBytes(OFFSET, payload);
        return aeronBuffer;
    }

    @Test
    void testDeserialization() {
        // given
        byte[] input = "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=1|38=1500000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);
        var payload = prepPayload(input);
        Order output = new Order(1L, 1, Side.BUY, 10853L, 1_500_000L);

        // when
        var result = deserializer.deserialize(payload, OFFSET, input.length);

        // then
        assertThat(result.orderId).isEqualTo(output.orderId);
        assertThat(result.instrumentId).isEqualTo(output.instrumentId);
        assertThat(result.side).isEqualTo(output.side);
        assertThat(result.price).isEqualTo(output.price);
        assertThat(result.leavesQty()).isEqualTo(output.leavesQty());
    }

    @Test
    void testDeserialization_MissingOrderIdTag_Throws() {
        // given
        byte[] input = "8=FIX.4.4|35=D|55=EUR/USD|54=1|38=1500000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);;
        var payload = prepPayload(input);

        // when / then
        assertThatThrownBy(() -> deserializer.deserialize(payload, OFFSET, input.length))
                .isInstanceOf(IncompleteOrderDefinitionException.class)
                .hasMessageContaining("Missing required tag: 11");
    }

    @Test
    void testDeserialization_MissingSideTag_Throws() {
        // given
        byte[] input = "8=FIX.4.4|35=D|11=1|55=EUR/USD|38=1500000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);
        var payload = prepPayload(input);

        // when / then
        assertThatThrownBy(() -> deserializer.deserialize(payload, OFFSET, input.length))
                .isInstanceOf(IncompleteOrderDefinitionException.class)
                .hasMessageContaining("Missing required side tag: 54");
    }

    @Test
    void testDeserialization_InvalidSideValue_Throws() {
        // given
        byte[] input = "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=9|38=1500000|40=2|44=1.0853|".getBytes(StandardCharsets.US_ASCII);
        var payload = prepPayload(input);

        // when / then
        assertThatThrownBy(() -> deserializer.deserialize(payload, OFFSET, input.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported side value");
    }

    @Test
    void testDeserialization_InvalidPrice_Throws() {
        // given
        byte[] input = "8=FIX.4.4|35=D|11=1|55=EUR/USD|54=1|38=1500000|40=2|44=1.08x3|".getBytes(StandardCharsets.US_ASCII);
        var payload = prepPayload(input);

        // when / then
        assertThatThrownBy(() -> deserializer.deserialize(payload, OFFSET, input.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid numeric value for tag 44");
    }

}
