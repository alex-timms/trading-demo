package ajt.serialization;

import org.agrona.MutableDirectBuffer;

import java.nio.ByteBuffer;

public interface SBESerializer<T> {
    int serialize(T o, MutableDirectBuffer buffer, int offset);
}
