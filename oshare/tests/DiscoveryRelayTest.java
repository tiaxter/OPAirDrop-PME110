package com.tlsu.oshareairdrop;

import java.util.ArrayList;
import java.util.Arrays;

public final class DiscoveryRelayTest {
    public static final class Parcel { public Object a; Parcel(Object a) { this.a = a; } }
    public interface Listener {
        Object asBinder();
        void e(Parcel p) throws Exception;
        void f(Parcel p) throws Exception;
        void g(Parcel p) throws Exception;
        void h(Parcel p) throws Exception;
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    public static void main(String[] args) throws Exception {
        ArrayList<String> events = new ArrayList<>(), forwarded = new ArrayList<>();
        DiscoveryRelay.Sink sink = (type, target) -> events.add(type + ":" + target);

        // No Google client: events still reach the bridge.
        Listener alone = (Listener) DiscoveryRelay.wrap(Listener.class, null, sink);
        alone.e(new Parcel("mac")); alone.h(new Parcel("mac")); alone.f(new Parcel("mac")); alone.g(new Parcel("mac"));
        check(events.equals(Arrays.asList("target:mac", "target_updated:mac", "target_lost:mac")), "standalone " + events);
        check(alone.asBinder() == null, "standalone binder");

        // Google client present: every call is forwarded once, including ranging data.
        Object binder = new Object();
        Listener google = new Listener() {
            public Object asBinder() { return binder; }
            public void e(Parcel p) { forwarded.add("e"); }
            public void f(Parcel p) { forwarded.add("f"); }
            public void g(Parcel p) throws Exception { throw new java.io.IOException("dead client"); }
            public void h(Parcel p) { forwarded.add("h"); }
        };
        events.clear();
        Listener shared = (Listener) DiscoveryRelay.wrap(Listener.class, google, sink);
        check(DiscoveryRelay.wrap(Listener.class, shared, sink) == shared, "double wrap");
        shared.e(new Parcel("mac")); shared.f(new Parcel("mac")); shared.h(new Parcel("mac"));
        check(forwarded.equals(Arrays.asList("e", "f", "h")) && shared.asBinder() == binder, "forwarding " + forwarded);
        try { shared.g(new Parcel("mac")); throw new AssertionError("client failure hidden"); }
        catch (java.io.IOException expected) { check(events.contains("target_lost:mac"), "lost before dead client"); }
        System.out.println("DiscoveryRelay passed: standalone, shared, lost mapping and dead client");
    }
}
