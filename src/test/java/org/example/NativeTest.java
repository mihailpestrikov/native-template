package org.example;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NativeTest {
    private static final boolean MAC = System.getProperty("os.name").startsWith("Mac");
    private static final String LIBM = MAC ? "libm.dylib" : "libm.so.6";
    private static final String LIBC = MAC ? "libc.dylib" : "libc.so.6";
    private static final String EXAMPLE = System.getProperty("example.library");

    interface MathLibrary {
        double sqrt(double x);
        double pow(double x, double y);
        double hypot(double x, double y);
    }

    interface StandardLibrary {
        int abs(int value);

        @NativeName("getpid")
        int getProcessId();
    }

    interface ExampleLibrary {
        double calculate(int a, double b, float c);
        long identity64(long value);
        float half(float value);

        @NativeName("store_value")
        void store(int value);

        @NativeName("read_value")
        int read();

        @NativeName("ascii_length")
        long length(String text);
    }

    interface MissingFunction {
        int no_such_function();
    }

    interface UnsupportedParameter {
        int abs(short value);
    }

    interface UnsupportedResult {
        @NativeName("getenv")
        String getEnv(String name);
    }

    private final ExampleLibrary example = load(EXAMPLE, ExampleLibrary.class);

    <T> T load(String library, Class<T> type) {
        return Native.load(library, type);
    }

    @Test
    void severalLibrariesWorkTogether() {
        var math = load(LIBM, MathLibrary.class);
        var libc = load(LIBC, StandardLibrary.class);
        for (int i = 1; i <= 100; i++) {
            assertEquals(i, math.sqrt(i * i));
            assertEquals(i, libc.abs(-i));
            assertEquals(i, example.identity64(i));
        }
        assertEquals(1024.0, math.pow(2, 10));
        assertEquals(5.0, math.hypot(3, 4));
        assertEquals(ProcessHandle.current().pid(), libc.getProcessId());
    }

    @Test
    void convertsAllTypes() {
        assertEquals(16.0, example.calculate(2, 3.5, 4.0f));
        assertEquals(5_000_000_000L, example.identity64(5_000_000_000L));
        assertEquals(-1.25f, example.half(-2.5f));
    }

    @Test
    void callsVoidAndNoArgumentFunctions() {
        example.store(42);
        assertEquals(42, example.read());
        example.store(-7);
        assertEquals(-7, example.read());
    }

    @Test
    void passesAsciiStrings() {
        assertEquals(5L, example.length("Hello"));
        assertEquals(0L, example.length(""));
    }

    @Test
    void rejectsInvalidStrings() {
        assertThrows(IllegalArgumentException.class, () -> example.length("a\0b"));
        assertThrows(IllegalArgumentException.class, () -> example.length("Привет"));
    }

    @Test
    void reportsBindingErrors() {
        assertLoadFails("no-such-library", "no-such-library", MathLibrary.class);
        assertLoadFails("no_such_function", EXAMPLE, MissingFunction.class);
        assertLoadFails("Unsupported type short", LIBC, UnsupportedParameter.class);
        assertLoadFails("Unsupported type java.lang.String", LIBC, UnsupportedResult.class);
    }

    @Test
    void supportsObjectMethods() {
        assertEquals(example, example);
        assertNotEquals(example, load(EXAMPLE, ExampleLibrary.class));
        assertEquals(example.hashCode(), example.hashCode());
        assertTrue(example.toString().contains(EXAMPLE));
    }

    private void assertLoadFails(String message, String library, Class<?> type) {
        var error = assertThrows(IllegalArgumentException.class, () -> load(library, type));
        assertTrue(error.getMessage().contains(message), error.getMessage());
    }
}
