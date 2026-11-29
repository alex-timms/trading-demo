package ajt.serialization.impl.sbe;

import ajt.common.enums.Side;
import ajt.order.Order;
import ajt.sbe.MessageHeaderEncoder;
import ajt.sbe.NewOrderSingleEncoder;
import ajt.sbe.OrderSide;
import ajt.serialization.SBESerializer;

import org.agrona.MutableDirectBuffer;


public class SBEOrderSerializer implements SBESerializer<Order> {

    private final MessageHeaderEncoder header = new MessageHeaderEncoder();
    private final NewOrderSingleEncoder newOrder = new NewOrderSingleEncoder();

    @Override
    public int serialize(Order o, MutableDirectBuffer buffer, int offset) {
        newOrder.wrapAndApplyHeader(buffer, offset, header)
                .clOrdId(o.orderId)
                .price(o.price)
                .orderQty(o.leavesQty())
                .instrumentId(o.instrumentId)
                .side(o.side == Side.BUY ? OrderSide.BUY : OrderSide.SELL);
        return MessageHeaderEncoder.ENCODED_LENGTH + newOrder.encodedLength();
    }
}
