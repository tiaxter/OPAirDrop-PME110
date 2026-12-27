package com.tlsu.oshareairdrop;

public final class ScreenPauseTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        long d = ScreenPause.DELAY_MS;
        check(ScreenPause.enabled(null) && ScreenPause.enabled("on") && !ScreenPause.enabled("off"), "setting");
        ScreenPause pause = new ScreenPause();
        check(!pause.due(true, false, false, 1000), "screen just went off");
        check(!pause.due(true, false, false, 1000 + d - 1), "still waiting");
        check(pause.due(true, false, false, 1000 + d), "paused");
        check(pause.due(true, false, false, 1000 + 9 * d), "stays paused");
        check(!pause.due(true, true, false, 1000 + 9 * d), "screen on resumes");
        check(!pause.due(true, false, false, 2000 + 9 * d), "delay starts again");
        check(!pause.due(true, false, true, 2000 + 11 * d), "never during a transfer");
        check(!pause.due(true, false, false, 1999 + 12 * d), "full delay after a transfer");
        check(pause.due(true, false, false, 2000 + 12 * d), "paused after a transfer");
        check(!pause.due(false, false, false, 2000 + 13 * d), "turned off");
        System.out.println("ScreenPause passed: setting, delay, transfers and resume");
    }
}
