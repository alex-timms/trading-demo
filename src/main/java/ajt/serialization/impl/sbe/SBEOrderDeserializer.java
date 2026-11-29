package ajt.serialization.impl.sbe;

import ajt.common.enums.Side;
import ajt.order.Order;
import ajt.sbe.MessageHeaderDecoder;
import ajt.sbe.NewOrderSingleDecoder;
import ajt.serialization.Deserializer;
import org.agrona.DirectBuffer;

public class SBEOrderDeserializer implements Deserializer<Order> {

    private final MessageHeaderDecoder header = new MessageHeaderDecoder();
    private final NewOrderSingleDecoder newOrder = new NewOrderSingleDecoder();

    @Override
    public Order deserialize(DirectBuffer buffer, int offset, int length) {
        if (length < MessageHeaderDecoder.ENCODED_LENGTH) {
            throw new IllegalArgumentException("Message too short for SBE header: " + length);
        }
        header.wrap(buffer, offset);
        if (header.schemaId() != NewOrderSingleDecoder.SCHEMA_ID) {
            throw new IllegalArgumentException("Unexpected schemaId: " + header.schemaId());
        }
        if (header.templateId() != NewOrderSingleDecoder.TEMPLATE_ID) {
            throw new IllegalArgumentException("Unexpected templateId: " + header.templateId());
        }
        if (length < MessageHeaderDecoder.ENCODED_LENGTH + header.blockLength()) {
            throw new IllegalArgumentException("Truncated NewOrderSingle: " + length + " bytes");
        }
        newOrder.wrap(buffer, offset + MessageHeaderDecoder.ENCODED_LENGTH, header.blockLength(), header.version());

        return new Order(
                newOrder.clOrdId(),
                newOrder.instrumentId(),
                toSide(newOrder.sideRaw()),
                newOrder.price(),
                newOrder.orderQty());
    }

    // sideRaw() avoids the generated enum's get(), which throws a generic message on unknown values
    private static Side toSide(short raw) {
        return switch (raw) {
            case 1 -> Side.BUY;
            case 2 -> Side.SELL;
            default -> throw new IllegalArgumentException("Unsupported side value: " + raw);
        };
    }

}
