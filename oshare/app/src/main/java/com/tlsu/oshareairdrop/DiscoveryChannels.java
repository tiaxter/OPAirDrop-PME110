package com.tlsu.oshareairdrop;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Keep AWDL on the opposite band from active Wi-Fi STA and 5/6 GHz SoftAP. */
public final class DiscoveryChannels {
    private static final int CHANNEL_24_GHZ = 6;
    private static final int CHANNEL_5_GHZ_HIGH = 149;
    private static final int CHANNEL_5_GHZ_LOW = 44;
    // Countries where Apple devices meet on 44; from the defaults of Mosey 90343 (flag 45718707).
    private static final java.util.Set<String> LOW_COUNTRIES = java.util.Set.of(
            "AT", "BE", "BG", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GB", "GR", "HR", "HU",
            "IE", "IL", "IT", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PS", "PT", "RO", "RS", "RU",
            "SE", "SI", "SK", "TR", "ZA");

    // Protobuf scalar last-occurrence-wins suffix forcing MTK-safe A-MSDU settings:
    // field 3 (daemon_amsdu) = 0 (false), field 7 (maxAmsduSizeMode) = 0 (ReceiverCapability).
    // MTK wondertap0 hard-caps MTU at 1500 and drops >1500B daemon A-MSDU frames.
    private static final byte[] MTK_SAFE_AMSDU_SUFFIX = new byte[]{0x18, 0x00, 0x38, 0x00};

    private DiscoveryChannels() {}

    /** 5 GHz AWDL channel for a country, or 6 where none can be used safely. */
    public static int fastChannel(String country) {
        // Unknown country: every Apple device also visits 6, but only one of 44 and 149.
        if (country == null || country.isEmpty()) return CHANNEL_24_GHZ;
        // Japan forbids 149 and allows 44 only indoors, which the phone cannot establish.
        if (country.equals("JP")) return CHANNEL_24_GHZ;
        return LOW_COUNTRIES.contains(country) ? CHANNEL_5_GHZ_LOW : CHANNEL_5_GHZ_HIGH;
    }

    public static boolean supported(int channel) {
        return channel == CHANNEL_24_GHZ || channel == CHANNEL_5_GHZ_LOW || channel == CHANNEL_5_GHZ_HIGH;
    }

    public static int channelForFrequency(int staMhz, int fast) {
        return is5GhzOr6Ghz(staMhz) ? CHANNEL_24_GHZ : fast;
    }

    /** Channel while Wi-Fi is on and keeps priority; staMhz is 0 when it is not connected. */
    public static int resolveChannel(int staMhz, boolean softAp5Ghz, int fast) {
        // Protect 5/6 GHz SoftAP visibility above all else: keep AWDL on 2.4 GHz Ch 6.
        if (softAp5Ghz) return CHANNEL_24_GHZ;
        // AWDL on 5 GHz makes the driver skip 5 GHz scans: without a connection the
        // phone would never see, and so never join, a 5 GHz network.
        if (!supportedBand(staMhz)) return CHANNEL_24_GHZ;
        return channelForFrequency(staMhz, fast);
    }

    public static List<?> select(String policy, int staMhz, boolean connected,
            List<?> requested, int channel) {
        boolean owned = ("same149".equals(policy) && staMhz == 5745)
                || ("cross5g".equals(policy) && staMhz == 5200)
                || ("auto".equals(policy) && supportedBand(staMhz));
        if (!owned || !connected || requested == null || requested.isEmpty()) return requested;
        if (supported(channel)) return List.of(channel);
        return "same149".equals(policy) ? List.of(CHANNEL_5_GHZ_HIGH) : requested;
    }

    /**
     * Build a complete MTK-safe StartMoseyConfig protobuf (Mosey 60715 / FFI v5).
     * Keeps daemon_amsdu=false (field 3) and maxAmsduSizeMode=ReceiverCapability (field 7)
     * so frames never exceed MTK wondertap0's fixed 1500-byte MTU, while enabling DBS,
     * rate adaptation, channel bandwidth, slot floors and stock queue sizing.
     */
    public static byte[] buildStartMoseyConfig(int channel, int staMhz) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64);
        writeVarintField(out, 1, 1); // is_dbs_supported = true
        if (staMhz > 0) writeVarintField(out, 2, staMhz); // sta_channel_freq
        writeVarintField(out, 3, 0); // daemon_amsdu = false (MTK MTU=1500 safety)
        writeVarintField(out, 6, 1); // rate_adaptation = true
        writeVarintField(out, 7, 0); // maxAmsduSizeMode = ReceiverCapability
        // field 8: targeted_utilizations = 6 x Data (0)
        writeTag(out, 8, 2);
        writeVarint(out, 6);
        for (int i = 0; i < 6; i++) out.write(0);
        // field 9: channel_bandwidth (0=Mhz20 for Ch6, 2=Mhz80 for 5GHz)
        int bandwidth = (channel == CHANNEL_24_GHZ) ? 0 : 2;
        if (bandwidth != 0) writeVarintField(out, 9, bandwidth);
        writeVarintField(out, 10, 10); // max_reschedule_interval_sec
        writeVarintField(out, 11, 10); // max_clock_skew_msec
        writeVarintField(out, 12, 10); // channel_hopping_request_latency_msec
        writeVarintField(out, 13, 2);  // poll_tsf_interval_sec
        writeVarintField(out, 14, channel == CHANNEL_24_GHZ ? 8 : 4); // min_slots_per_channel
        writeVarintField(out, 16, 12); // min_px_slots_in_master_sync_state
        writeVarintField(out, 18, 8192);
        writeVarintField(out, 19, 8192);
        writeVarintField(out, 20, 16);
        writeVarintField(out, 21, 32);
        writeVarintField(out, 22, 32);
        writeVarintField(out, 23, 64);
        writeVarintField(out, 24, 16777216);
        return out.toByteArray();
    }

    /** Ensure any StartMoseyConfig passed to the daemon disables daemon_amsdu/Jumbo on MTK. */
    public static byte[] sanitizeStartMoseyConfig(byte[] original, int channel, int staMhz) {
        if (original == null || original.length == 0) {
            return buildStartMoseyConfig(channel, staMhz);
        }
        byte[] result = new byte[original.length + MTK_SAFE_AMSDU_SUFFIX.length];
        System.arraycopy(original, 0, result, 0, original.length);
        System.arraycopy(MTK_SAFE_AMSDU_SUFFIX, 0, result, original.length, MTK_SAFE_AMSDU_SUFFIX.length);
        return result;
    }

    private static void writeVarintField(ByteArrayOutputStream out, int fieldNumber, int value) {
        writeTag(out, fieldNumber, 0);
        writeVarint(out, value);
    }

    private static void writeTag(ByteArrayOutputStream out, int fieldNumber, int wireType) {
        writeVarint(out, (fieldNumber << 3) | wireType);
    }

    private static void writeVarint(ByteArrayOutputStream out, int value) {
        int v = value;
        while ((v & ~0x7f) != 0) {
            out.write((v & 0x7f) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static boolean supportedBand(int frequency) {
        return is24Ghz(frequency) || is5GhzOr6Ghz(frequency);
    }

    private static boolean is24Ghz(int frequency) {
        return frequency >= 2400 && frequency <= 2484;
    }

    private static boolean is5GhzOr6Ghz(int frequency) {
        return frequency >= 5150 && frequency <= 7125;
    }
}
