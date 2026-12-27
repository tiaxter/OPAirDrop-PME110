package com.tlsu.oshareairdrop;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Observes Mosey 90343 discovery through its IShareTargetDiscoveredCallback (arc).
 * Works with the listener of Google Play services, or without one: Mosey drops
 * every discovered peer until some client has registered a listener.
 */
final class DiscoveryRelay implements InvocationHandler {
    interface Sink { void event(String type, Object target); }

    private final Object original;
    private final Sink sink;

    private DiscoveryRelay(Object original, Sink sink) { this.original = original; this.sink = sink; }

    /** @param original listener of the native client, or null when only the bridge listens */
    static Object wrap(Class<?> type, Object original, Sink sink) {
        if (original != null && Proxy.isProxyClass(original.getClass())
                && Proxy.getInvocationHandler(original) instanceof DiscoveryRelay) return original;
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, new DiscoveryRelay(original, sink));
    }

    /** arc methods by AIDL transaction: e=1 discovered, g=2 lost, f=3 ranging data, h=4 updated. */
    private static String event(String method) {
        switch (method) {
            case "e": return "target";
            case "g": return "target_lost";
            case "h": return "target_updated";
            default: return null;
        }
    }

    @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        switch (method.getName()) {
            case "toString": return "OPAirDropDiscoveryRelay(" + original + ")";
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return args != null && proxy == args[0];
            default:
        }
        String type = args != null && args.length == 1 && args[0] != null ? event(method.getName()) : null;
        if (type != null) {
            Field target = args[0].getClass().getDeclaredField("a");
            target.setAccessible(true);
            Object value = target.get(args[0]);
            if (value != null) sink.event(type, value);
        }
        if (original == null) return null;
        // Mosey handles RemoteException from a dead client; do not hide it in a wrapper.
        try { method.setAccessible(true); return method.invoke(original, args); }
        catch (InvocationTargetException failure) { throw failure.getCause(); }
    }
}
