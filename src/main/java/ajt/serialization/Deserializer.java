package ajt.serialization;

import org.agrona.DirectBuffer;


public interface Deserializer<T> {

    T deserialize(DirectBuffer buffer, int offset, int length);
}
