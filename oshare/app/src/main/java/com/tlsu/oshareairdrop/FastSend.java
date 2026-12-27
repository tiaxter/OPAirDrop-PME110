package com.tlsu.oshareairdrop;

/**
 * One large send that borrows the 5 GHz channel while the phone stays joined to 5 GHz Wi-Fi.
 * The driver then alternates both channels, so the phone's own network nearly stops until the
 * send ends. The channel is held only while this object's transfer lease is current.
 */
final class FastSend<T> {
    static final String SETTING = "opairshare_fast_send";
    /** Smaller files finish on Ch 6 before a switch and a new discovery would pay off. */
    static final long MIN_BYTES = 5_000_000L;
    /** The peer was found again 2 to 4 s after a switch in tests. */
    static final long FIND_TIMEOUT_MS = 8_000L;

    final OutgoingTransfers.Lease<T> lease;
    volatile boolean borrowing, submitted;
    private volatile long foundAt = -1;

    FastSend(OutgoingTransfers.Lease<T> lease) { this.lease = lease; }

    static boolean worthwhile(long bytes, String setting) {
        return bytes >= MIN_BYTES && !"off".equals(setting);
    }

    void found(long id, long now) { if (id == lease.targetId) foundAt = now; }

    /** Peers reported before discovery stopped for the switch say nothing about the new channel. */
    boolean foundSince(long discoveryStoppedAt) { return foundAt > discoveryStoppedAt; }
}
