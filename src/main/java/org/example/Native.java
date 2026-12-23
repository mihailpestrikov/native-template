package org.example;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static java.lang.foreign.ValueLayout.*;

public final class Native {
    private static final Map<Class<?>, MemoryLayout> LAYOUTS = Map.of(
            int.class, JAVA_INT,
            long.class, JAVA_LONG,
            float.class, JAVA_FLOAT,
            double.class, JAVA_DOUBLE);

    private interface Call {
        Object invoke(Object[] args) throws Throwable;
    }

    private Native() {
    }

    // простой вариант
    // invokeWithArguments подгоняет типы аргументов при каждом вызове
    public static <T> T load(String library, Class<T> type) {
        return implement(library, type, handle -> handle::invokeWithArguments);
    }

    // быстрый вариант
    // типы приводятся один раз при загрузке и дальше работает invokeExact
    public static <T> T loadFast(String library, Class<T> type) {
        return implement(library, type, handle -> {
            var prepared = handle.asSpreader(Object[].class, handle.type().parameterCount())
                    .asType(MethodType.methodType(Object.class, Object[].class));
            return args -> (Object) prepared.invokeExact(args);
        });
    }

    // общая часть двух вариантов
    // загружает библиотеку и создаёт реализацию интерфейса через proxy
    private static <T> T implement(String library, Class<T> type, Function<MethodHandle, Call> strategy) {
        var symbols = SymbolLookup.libraryLookup(library, Arena.global());
        var calls = new HashMap<Method, Call>();
        for (var method : type.getMethods()) {
            if (!Modifier.isStatic(method.getModifiers())) {
                var call = strategy.apply(bind(symbols, method));
                var hasStrings = List.of(method.getParameterTypes()).contains(String.class);
                calls.put(method, hasStrings ? withStrings(call) : call);
            }
        }
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            var call = calls.get(method);
            if (call != null) {
                return call.invoke(args == null ? new Object[0] : args);
            }
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> type.getName() + "[" + library + "]";
            };
        }));
    }

    // находит функцию по имени и строит её сигнатуру по типам метода
    private static MethodHandle bind(SymbolLookup symbols, Method method) {
        var annotation = method.getAnnotation(NativeName.class);
        var name = annotation != null ? annotation.value() : method.getName();
        var address = symbols.find(name).orElseThrow(() ->
                new IllegalArgumentException("Native function '" + name + "' not found for " + method));

        var parameters = Stream.of(method.getParameterTypes())
                .map(type -> type == String.class ? ADDRESS : layout(type, method))
                .toArray(MemoryLayout[]::new);
        var result = method.getReturnType();
        var signature = result == void.class
                ? FunctionDescriptor.ofVoid(parameters)
                : FunctionDescriptor.of(layout(result, method), parameters);
        return Linker.nativeLinker().downcallHandle(address, signature);
    }

    private static MemoryLayout layout(Class<?> type, Method method) {
        var layout = LAYOUTS.get(type);
        if (layout == null) {
            throw new IllegalArgumentException("Unsupported type " + type.getTypeName() + " in " + method);
        }
        return layout;
    }

    // копирует строки в нативную память и освобождает её после вызова
    private static Call withStrings(Call call) {
        return args -> {
            try (var arena = Arena.ofConfined()) {
                return call.invoke(Stream.of(args)
                        .map(arg -> arg instanceof String text ? toNative(text, arena) : arg)
                        .toArray());
            }
        };
    }

    private static MemorySegment toNative(String text, Arena arena) {
        if (text.chars().anyMatch(c -> c == 0 || c > 127)) {
            throw new IllegalArgumentException("Only ASCII strings without null characters are supported");
        }
        return arena.allocateFrom(text);
    }
}
