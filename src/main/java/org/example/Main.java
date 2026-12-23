package org.example;

public class Main {
    interface Example {
        double calculate(int a, double b, float c);

        @NativeName("ascii_length")
        long length(String text);
    }

    public static void main(String[] args) {
        var library = System.getProperty("example.library");
        var example = Native.load(library, Example.class);
        var fast = Native.loadFast(library, Example.class);
        System.out.println("calculate(2, 3.5, 4.0f) = " + example.calculate(2, 3.5, 4.0f));
        System.out.println("ascii_length(\"Hello\") = " + fast.length("Hello"));
    }
}
