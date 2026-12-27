package com.tlsu.oshareairdrop;

/**
 * Decides when the AWDL session may stop because nobody is using the phone. The MediaTek
 * daemon keeps about half a CPU core busy for as long as a session exists.
 */
final class ScreenPause {
    static final String SETTING = "opairshare_screen_pause";
    static final long DELAY_MS = 120_000L;

    private long idleSince = -1;

    static boolean enabled(String setting) { return !"off".equals(setting); }

    /** Times are elapsed real time, so that deep sleep counts. A transfer restarts the delay. */
    boolean due(boolean allowed, boolean screenOn, boolean busy, long now) {
        if (!allowed || screenOn) { idleSince = -1; return false; }
        if (busy || idleSince < 0) { idleSince = now; return false; }
        return now - idleSince >= DELAY_MS;
    }
}
