package ajt.serialization.impl.refined;

import ajt.common.constants.FIX;
import ajt.common.enums.Side;
import ajt.common.exceptions.IncompleteOrderDefinitionException;
import ajt.order.Order;
import ajt.serialization.Deserializer;
import org.agrona.DirectBuffer;

/*
Replaced by SBEOrderDeserializer. Kept for benchmarking tests for performance analysis.
Would be removed in production system.
 */
@Deprecated
public class DeserializeOrder implements Deserializer<Order> {
    private DirectBuffer buffer;
    private int pos;
    private int end;
    private static final int INSTRUMENT_ID = 1;

    @Override
    public Order deserialize(DirectBuffer db, int offset, int length) {
        if (db == null) throw new IllegalArgumentException("Order payload cannot be null");
        this.buffer = db;
        this.pos = offset;
        this.end = offset + length;

        long orderId = 0, qty = 0, price = 0;
        Side side = null;
        boolean hasOrderId = false, hasQty = false, hasPrice = false;

        int tag;
        while ((tag = readTag()) != -1) {
            switch (tag) {
                case FIX.TAGS.ORDER_ID_TAG -> {
                    orderId = readLongValue(FIX.TAGS.ORDER_ID_TAG);
                    hasOrderId = true;
                }
                case FIX.TAGS.QUANTITY_TAG -> {
                    qty = readLongValue(FIX.TAGS.QUANTITY_TAG);
                    hasQty = true;
                }
                case FIX.TAGS.PRICE_TAG -> {
                    price = readScaledPrice();
                    hasPrice = true;
                }
                case FIX.TAGS.SIDE_TAG -> side = readSideValue();
                default -> skipValue();
            }
        }

        validateOrder(hasOrderId, hasQty, hasPrice, side);
        return new Order(orderId, INSTRUMENT_ID, side, price, qty);
    }

    private int readTag() {
        while (hasRemaining()) {
            int first = next();
            if (first == FIX.SYMBOLS.SEPARATOR) {
                continue;
            }
            if (!isDigit(first)) {
                throw new IllegalArgumentException("Invalid tag start: " + (char) first);
            }

            int tag = first - '0';
            while (hasRemaining()) {
                int next = buffer.getByte(pos);
                pos++;
                if (next == FIX.SYMBOLS.EQUAL) {
                    return tag;
                }
                if (!isDigit(next)) {
                    throw new IllegalArgumentException("Invalid tag character: " + (char) next);
                }
                tag = (tag * 10) + (next - '0');
            }
            throw new IllegalArgumentException("Malformed tag: missing '=' delimiter");
        }

        return -1;
    }

    private long readLongValue(int tag) {
        long value = 0L;
        boolean hasDigit = false;

        while (hasRemaining()) {
            int c = next();
            if (c == FIX.SYMBOLS.SEPARATOR) {
                break;
            }
            if (!isDigit(c)) {
                throw new IllegalArgumentException("Invalid numeric value for tag " + tag);
            }
            hasDigit = true;
            value = (value * 10L) + (c - '0');
        }
        if (!hasDigit) {
            throw new IllegalArgumentException("Missing required tag: " + tag);
        }
        return value;
    }

    private long readScaledPrice() {
        long whole = 0L;
        long fractional = 0L;
        int fractionalDigits = 0;
        boolean seenDot = false;
        boolean hasDigit = false;

        while (hasRemaining()) {
            int c = next();
            if (c == FIX.SYMBOLS.SEPARATOR) {
                break;
            }
            if (c == '.') {
                if (seenDot) {
                    throw new IllegalArgumentException("Invalid numeric value for tag " + FIX.TAGS.PRICE_TAG);
                }
                seenDot = true;
                continue;
            }
            if (!isDigit(c)) {
                throw new IllegalArgumentException("Invalid numeric value for tag " + FIX.TAGS.PRICE_TAG);
            }
            hasDigit = true;
            int digit = c - '0';
            if (!seenDot) {
                whole = (whole * 10L) + digit;
            } else {
                if (fractionalDigits >= 4) {
                    throw new IllegalArgumentException("Tag " + FIX.TAGS.PRICE_TAG + " supports up to 4 decimal places");
                }
                fractional = (fractional * 10L) + digit;
                fractionalDigits++;
            }
        }
        if (!hasDigit) {
            throw new IllegalArgumentException("Missing required tag: " + FIX.TAGS.PRICE_TAG);
        }

        while (fractionalDigits < 4) {
            fractional *= 10L;
            fractionalDigits++;
        }

        return (whole * 10_000L) + fractional;
    }

    private Side readSideValue() {
        if (pos > end) {
            throw new IllegalArgumentException("Missing required side tag: " + FIX.TAGS.SIDE_TAG);
        }
        int sideRaw = buffer.getByte(pos);
        pos++;
        Side side = switch (sideRaw) {
            case '1' -> Side.BUY;
            case '2' -> Side.SELL;
            default -> throw new IllegalArgumentException("Unsupported side value: " + (char) sideRaw);
        };
        if (hasRemaining()) {
            int c = next();
            if (c != FIX.SYMBOLS.SEPARATOR) {
                throw new IllegalArgumentException("Invalid side value for tag " + FIX.TAGS.SIDE_TAG);
            }
        }
        return side;
    }

    private void validateOrder(boolean orderId, boolean qty, boolean price, Side side) {
        if (!orderId) {
            throw new IncompleteOrderDefinitionException("Missing required tag: " + FIX.TAGS.ORDER_ID_TAG);
        }
        if (!qty) {
            throw new IncompleteOrderDefinitionException("Missing required tag: " + FIX.TAGS.QUANTITY_TAG);
        }
        if (!price) {
            throw new IncompleteOrderDefinitionException("Missing required tag: " + FIX.TAGS.PRICE_TAG);
        }
        if (side == null) {
            throw new IncompleteOrderDefinitionException("Missing required side tag: " + FIX.TAGS.SIDE_TAG);
        }
    }

    private void skipValue() {
        while (hasRemaining()) {
            int c = next();
            if (c == FIX.SYMBOLS.SEPARATOR) {
                return;
            }
        }
    }

    private boolean hasRemaining() { return pos < end; }
    private int next()             { return buffer.getByte(pos++); }

    private boolean isDigit(int c) {
        return c >= '0' && c <= '9';
    }
}
