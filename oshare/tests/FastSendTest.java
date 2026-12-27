package com.tlsu.oshareairdrop;

public final class FastSendTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        check(!FastSend.worthwhile(FastSend.MIN_BYTES - 1, null), "small file stays on Ch 6");
        check(FastSend.worthwhile(FastSend.MIN_BYTES, null), "on by default");
        check(FastSend.worthwhile(FastSend.MIN_BYTES, "on"), "enabled");
        check(!FastSend.worthwhile(Long.MAX_VALUE, "off"), "disabled");
        OutgoingTransfers<String> transfers = new OutgoingTransfers<>();
        FastSend<String> send = new FastSend<>(transfers.begin(7, "files"));
        check(!send.foundSince(0), "nothing found yet");
        send.found(7, 100);
        check(!send.foundSince(100), "peer from the old channel");
        send.found(8, 300);
        check(!send.foundSince(200), "another peer");
        send.found(7, 300);
        check(send.foundSince(200), "peer found on the new channel");
        check(transfers.isCurrent(send.lease), "lease held");
        transfers.finish(send.lease);
        check(!transfers.isCurrent(send.lease), "any end releases the channel");
        System.out.println("FastSend passed: threshold, setting, fresh peer and release");
    }
}
