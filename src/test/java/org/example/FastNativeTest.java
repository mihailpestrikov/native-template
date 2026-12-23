package org.example;

class FastNativeTest extends NativeTest {
    @Override
    <T> T load(String library, Class<T> type) {
        return Native.loadFast(library, type);
    }
}
