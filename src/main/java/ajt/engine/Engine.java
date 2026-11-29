package ajt.engine;

import org.agrona.DirectBuffer;

public interface Engine {

    void onNewOrder(DirectBuffer buffer, int offset, int length);
}
