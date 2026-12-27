package com.tlsu.oshareairdrop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseIntArray;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.NetworkInterface;

/** Own the native AWDL session across Wi-Fi band changes, 5 GHz SoftAP and Wi-Fi toggles. */
final class NativeNetworkLease {
    private static final String TAG = "OShareAirDrop";
    private static final String SERVICE = "com.google.android.moseyservice.IMoseyService/default";
    private static final IBinder TOKEN = new Binder();
    private static final ThreadLocal<Boolean> INTERNAL_STOP = ThreadLocal.withInitial(() -> false);
    private static final int WIFI_AP_STATE_ENABLING = 12;
    private static final int WIFI_AP_STATE_ENABLED = 13;
    private static final int SOFTAP_BAND_5GHZ = 2;
    private static final int SOFTAP_BAND_6GHZ = 4;
    private static final long SWITCH_DEBOUNCE_MS = 1500L;

    private static volatile boolean requested;
    private static volatile Object client;
    private static volatile boolean installed;
    private static final android.os.Handler PULSE_HANDLER =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable CHANNEL_READY_PULSE =
            () -> BridgeMessenger.execute(ProviderApi::pulseDiscoveryAfterChannelStart);
    private static volatile int activeChannel;
    private static volatile long lastDaemonStartAt;
    private static volatile String lastCountry = "";

    private static boolean moseyInterfaceUp() {
        try {
            java.net.NetworkInterface iface = java.net.NetworkInterface.getByName("mosey0");
            return iface != null && iface.isUp();
        } catch (Throwable ignored) {
            return false;
        }
    }
    private static volatile boolean wifiOffYielded;
    private static volatile boolean softApBroadcastActive;
    private static volatile Handler leaseHandler;
    private static final ScreenPause SCREEN_PAUSE = new ScreenPause();
    /** The session was stopped for the screen; discovery and advertising wait for its return. */
    private static volatile boolean screenPaused;
    /** The session must stay down now, whoever asks for it. */
    private static volatile boolean screenHold;
    private static int pendingChannel;
    private static long pendingChannelSince;
    private static long lastMissingLog;
    private static long lastBusyDeferLog;

    private NativeNetworkLease() {}

    static boolean ownsSession() { return requested && enabled(); }

    static boolean hotspotCoexistenceReady() {
        try {
            if (!realSessionReady() || !isSoftApActive()) return false;
            int ch = activeChannel != 0 ? activeChannel : selectedChannel();
            return isSoftAp5GhzActive() ? ch == 6 : ch == fastChannel();
        } catch (Throwable failure) { return false; }
    }

    private static WifiManager wifiManager() {
        Context context = HostContext.get();
        if (context == null) return null;
        Context app = context.getApplicationContext();
        return (WifiManager) (app == null ? context : app).getSystemService(Context.WIFI_SERVICE);
    }

    static boolean isWifiEnabled() {
        try {
            WifiManager wifi = wifiManager();
            return wifi != null && wifi.isWifiEnabled();
        } catch (Throwable failure) {
            return true;
        }
    }

    private static boolean isScreenOn() {
        try { return HostContext.get().getSystemService(android.os.PowerManager.class).isInteractive(); }
        catch (Throwable failure) { return true; }
    }

    /** Quick Share alone restarts nothing after a stop, so only sessions that OShare receives may pause. */
    private static boolean screenPauseAllowed() {
        try {
            return ShareModeRuntime.current().usesOShare() && ScreenPause.enabled(
                    android.provider.Settings.Global.getString(
                            HostContext.get().getContentResolver(), ScreenPause.SETTING));
        } catch (Throwable failure) { return false; }
    }

    /** Returns true while the session has to stay down. */
    private static boolean pauseForScreenLocked() {
        boolean screenOn = isScreenOn();
        boolean due = SCREEN_PAUSE.due(!screenOn && screenPauseAllowed(), screenOn,
                !screenOn && ProviderApi.isTransferBusy(), SystemClock.elapsedRealtime());
        screenHold = due;
        if (due && !screenPaused) {
            // Discovery and advertising stay suspended until the session is back; otherwise
            // Mosey would start the daemon again by itself.
            ReceiveController.suspendForChannelSwitch();
            screenPaused = true;
            releaseDaemonLocked("screen_off");
        }
        return due;
    }

    private static void endScreenPauseLocked(String reason) {
        if (!screenPaused) return;
        screenPaused = false;
        Log.i(TAG, "NATIVE_LEASE screen pause ended reason=" + reason);
        ReceiveController.resumeAfterChannelSwitch();
    }

    private static String systemProperty(String key) {
        try {
            String value = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return value == null ? "" : value;
        } catch (Throwable failure) {
            return "";
        }
    }

    private static boolean isSoftApInterfaceUp() {
        try {
            if (new File("/sys/class/net/ap0").exists()) return true;
        } catch (Throwable ignored) {}
        try {
            NetworkInterface ap = NetworkInterface.getByName("ap0");
            return ap != null && ap.isUp();
        } catch (Throwable failure) {
            return false;
        }
    }

    static boolean isSoftApActive() {
        if (softApBroadcastActive || "1".equals(systemProperty("debug.opairshare.softap_5g"))) return true;
        if (isSoftApInterfaceUp()) return true;
        try {
            WifiManager wifi = wifiManager();
            if (wifi == null) return false;
            int state = (Integer) WifiManager.class.getMethod("getWifiApState").invoke(wifi);
            return state == WIFI_AP_STATE_ENABLING || state == WIFI_AP_STATE_ENABLED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isSoftAp5GhzActive() {
        String guardHint = systemProperty("debug.opairshare.softap_5g");
        if ("1".equals(guardHint)) return true;
        if (!isSoftApActive()) return false;
        if ("0".equals(guardHint)) return false;
        try {
            WifiManager wifi = wifiManager();
            if (wifi == null) return true;
            Object cfg = WifiManager.class.getMethod("getSoftApConfiguration").invoke(wifi);
            if (cfg == null) return true;
            try {
                Object channelsObj = cfg.getClass().getMethod("getChannels").invoke(cfg);
                if (channelsObj instanceof SparseIntArray channels && channels.size() > 0) {
                    boolean hasHighBand = false;
                    for (int i = 0; i < channels.size(); i++) {
                        int band = channels.keyAt(i);
                        if ((band & (SOFTAP_BAND_5GHZ | SOFTAP_BAND_6GHZ)) != 0) {
                            hasHighBand = true;
                            break;
                        }
                    }
                    return hasHighBand;
                }
            } catch (Throwable ignored) {}
            int band = (Integer) cfg.getClass().getMethod("getBand").invoke(cfg);
            return (band & (SOFTAP_BAND_5GHZ | SOFTAP_BAND_6GHZ)) != 0;
        } catch (Throwable failure) {
            // If SoftAP is active but config cannot be inspected, assume 5 GHz to protect visibility.
            return true;
        }
    }

    private static int explicitChannel() {
        try {
            String value = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, "debug.opairshare.awdl_channel", "");
            if (value != null && value.matches("[0-9]{1,3}")) {
                int channel = Integer.parseInt(value);
                if (channel >= 1 && channel <= 165) return channel;
            }
        } catch (Throwable failure) {
            Log.w(TAG, "AWDL channel override unavailable", failure);
        }
        return 0;
    }

    static int connectedWifiFrequency() {
        try {
            WifiManager wifi = wifiManager();
            if (wifi == null || !wifi.isWifiEnabled()) return 0;
            WifiInfo info = wifi.getConnectionInfo();
            if (info == null || info.getSupplicantState() != SupplicantState.COMPLETED) return 0;
            return info.getFrequency();
        } catch (Throwable failure) {
            Log.w(TAG, "connected Wi-Fi frequency unavailable", failure);
            return 0;
        }
    }

    static boolean isDisconnect5gMode() {
        String prop = systemProperty("debug.opairshare.wifi5g_mode");
        if ("disconnect5g".equals(prop)) return true;
        if ("coexist".equals(prop)) return false;
        try {
            Context context = HostContext.get();
            if (context != null) {
                String stored = android.provider.Settings.Global.getString(
                        context.getContentResolver(), "opairshare_wifi5g_mode");
                return !"coexist".equals(stored);
            }
        } catch (Throwable ignored) {}
        return true;
    }

    static int selectedChannel() {
        int explicit = explicitChannel();
        if (explicit != 0) return explicit;
        boolean softAp5g = isSoftAp5GhzActive();
        if (softAp5g) return 6;
        // Wi-Fi OFF or disconnect5g mode frees the 5 GHz radio for the fast channel of this country.
        int fast = fastChannel();
        if (!isWifiEnabled() || isDisconnect5gMode() || ProviderApi.fastSendActive()) return fast;
        return DiscoveryChannels.resolveChannel(
                connectedWifiFrequency(), false, fast);
    }

    static String diagnostics() {
        try {
            ClassLoader loader = ProviderHolder.loader();
            boolean legacy = Mosey27391.supported(loader);
            boolean v90343 = Mosey90343.supported(loader);
            WifiManager wifi = wifiManager();
            boolean wifiEnabled = wifi != null && wifi.isWifiEnabled();
            int wifiState = wifi == null ? -1 : wifi.getWifiState();
            StringBuilder out = new StringBuilder();
            out.append("requested=").append(requested)
                    .append(" ready=").append(realSessionReady())
                    .append(" wifi=").append(wifiEnabled)
                    .append(" wifiState=").append(wifiState)
                    .append(" wifiFrequency=").append(connectedWifiFrequency())
                    .append(" softAp5Ghz=").append(isSoftAp5GhzActive())
                    .append(" wifi5gMode=").append(isDisconnect5gMode() ? "disconnect5g" : "coexist")
                    .append(" wifiOffYielded=").append(wifiOffYielded)
                    .append(" screenPaused=").append(screenPaused)
                    .append(" activeChannel=").append(activeChannel)
                    .append(" selectedChannel=").append(selectedChannel());
            Object provider = ProviderHolder.get();
            if (provider != null) {
                try {
                    Object controller = provider.getClass().getField("a").get(provider);
                    if (controller != null) {
                        Class<?> type = controller.getClass();
                        if (legacy) {
                            Object slot = type.getField("i").get(controller);
                            Object job = slot == null ? null : slot.getClass().getField("a").get(slot);
                            Field running = type.getDeclaredField("H");
                            running.setAccessible(true);
                            out.append(" controllerRunning=").append(running.getBoolean(controller))
                                    .append(" channels=").append(type.getField("o").get(controller))
                                    .append(" startJob=").append(job)
                                    .append(" modernStart=").append(loader.loadClass("cyp").getMethod("o").invoke(null))
                                    .append(" completionEvent=").append(loader.loadClass("cyz").getMethod("d").invoke(null));
                        } else if ("byt".equals(type.getName()) || "bzf".equals(type.getName())) {
                            Object slot = type.getField("l").get(controller);
                            Object job = slot == null ? null : slot.getClass().getField("a").get(slot);
                            out.append(" startJob=").append(job)
                                    .append(" controllerJob=").append(type.getField("t").get(controller));
                        }
                    }
                } catch (Throwable ignored) {}
            }
            return out.toString();
        } catch (Throwable failure) { return "unavailable=" + failure; }
    }

    private static boolean enabled() {
        try {
            return "1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, "debug.opairshare.nativenet", ""));
        } catch (Throwable failure) {
            return false;
        }
    }

    static synchronized void install(Entry entry, ClassLoader loader) {
        if (installed) return;
        installed = true;
        boolean version27391 = Mosey27391.supported(loader);
        boolean v90343 = Mosey90343.supported(loader);
        if (!version27391) {
            try {
                Class<?> binder = loader.loadClass("com.google.android.moseyservice.IMoseyService$Stub");
                Method asInterface = binder.getMethod("asInterface", IBinder.class);
                var constructor = loader.loadClass(v90343 ? "bxh" : "bwy").getConstructor(
                        loader.loadClass("com.google.android.moseyservice.IMoseyService"));
                Method resolve = loader.loadClass(v90343 ? "bxi" : "bwz").getDeclaredMethod("a");
                entry.hook(resolve).intercept(chain -> {
                    IBinder service = (IBinder) Class.forName("android.os.ServiceManager")
                            .getMethod("checkService", String.class).invoke(null, SERVICE);
                    if (service == null || !service.isBinderAlive()) return chain.proceed();
                    return constructor.newInstance(asInterface.invoke(null, service));
                });
            } catch (Throwable failure) { Log.e(TAG, "local daemon client unavailable" + (v90343 ? " (90343)" : " (60715)"), failure); }
        }
        try {
            // Keep controller selection and every daemon start on the same
            // opposite-band / SoftAP-safe channel.
            String ctrlCls = version27391 ? "boe" : (v90343 ? "bzf" : "byt");
            String contCls = version27391 ? "dcz" : (v90343 ? "due" : "dqd");
            Method channels = loader.loadClass(ctrlCls).getDeclaredMethod(
                    version27391 ? "c" : "b", loader.loadClass(contCls));
            entry.hook(channels).intercept(chain -> {
                NetworkInterface network = NetworkInterface.getByName("mosey0");
                if (ownsSession() && network != null && network.isUp()) {
                    int channel = selectedChannel();
                    entry.log(Log.INFO, TAG, "NATIVE_CHANNEL preparation channel=" + channel);
                    return java.util.Collections.singletonList(channel);
                }
                entry.log(Log.INFO, TAG, "NATIVE_CHANNEL stock preparation requested=" + requested
                        + " iface=" + (network != null));
                return chain.proceed();
            });
            Method select = loader.loadClass(ctrlCls).getDeclaredMethod("a", int.class,
                    Integer.class, java.util.List.class, loader.loadClass(contCls));
            entry.hook(select).intercept(chain -> {
                if (ownsSession()) return java.util.Collections.singletonList(selectedChannel());
                return chain.proceed();
            });
            Method start = loader.loadClass(version27391 ? "bmc" : (v90343 ? "bxh" : "bwy"))
                    .getDeclaredMethod(version27391 ? "d" : (v90343 ? "e" : "f"), int[].class,
                            IBinder.class, byte[].class);
            entry.hook(start).intercept(chain -> {
                if (!ownsSession()) return chain.proceed();
                if (screenHold && !isScreenOn()) {
                    entry.log(Log.INFO, TAG, "NATIVE_CHANNEL ignored daemon start while paused");
                    return null;
                }
                int channel = selectedChannel();
                Object[] args = chain.getArgs().toArray();
                args[0] = new int[]{channel};
                if (!version27391) {
                    args[2] = DiscoveryChannels.sanitizeStartMoseyConfig(
                            (byte[]) args[2], channel, connectedWifiFrequency());
                }
                long nowStart = android.os.SystemClock.elapsedRealtime();
                if (activeChannel == channel && (nowStart - lastDaemonStartAt) < 5000L && moseyInterfaceUp()) {
                    entry.log(Log.INFO, TAG, "NATIVE_CHANNEL skipped duplicate daemon start channel=" + channel);
                    return null;
                }
                entry.log(Log.INFO, TAG, "NATIVE_CHANNEL daemon start channel=" + channel
                        + " cfgBytes=" + (args[2] == null ? 0 : ((byte[]) args[2]).length));
                Object result = chain.proceed(args);
                activeChannel = channel;
                lastDaemonStartAt = android.os.SystemClock.elapsedRealtime();
                // Debounce discovery pulse so it fires once right after repeated cold-boot
                // daemon starts settle, guaranteeing first-open discovery without a second open.
                PULSE_HANDLER.removeCallbacks(CHANNEL_READY_PULSE);
                PULSE_HANDLER.postDelayed(CHANNEL_READY_PULSE, 600L);
                return result;
            });
            String[] phases = version27391 ? new String[]{"c", "l"} : new String[]{"b", "i"};
            for (String phase : phases) {
                for (Method method : loader.loadClass(ctrlCls).getDeclaredMethods()) {
                    if (!method.getName().equals(phase)) continue;
                    entry.hook(method).intercept(chain -> {
                        entry.log(Log.INFO, TAG, "NATIVE_PREPARE enter " + phase);
                        Object result = chain.proceed();
                        entry.log(Log.INFO, TAG, "NATIVE_PREPARE return " + phase + " result=" + result);
                        return result;
                    });
                }
            }
        } catch (Throwable failure) { Log.w(TAG, "NATIVE_CHANNEL preparation adaptation unavailable", failure); }
        if (version27391) {
            try {
                // 27391 combines Aware, Direct and AP readiness in bny.b(4 args).
                Method coexist = loader.loadClass("bny").getDeclaredMethod("b",
                        Object.class, Object.class, Object.class, Object.class);
                entry.hook(coexist).intercept(chain -> {
                    if (hotspotCoexistenceReady()
                            && Boolean.FALSE.equals(chain.getArg(0))
                            && Boolean.FALSE.equals(chain.getArg(1))
                            && Boolean.FALSE.equals(chain.getArg(2))) {
                        entry.log(Log.INFO, TAG, "NATIVE_COEX retaining active AP with ready Ch6 lease (27391)");
                        Object[] args = chain.getArgs().toArray();
                        args[2] = Boolean.TRUE;
                        return chain.proceed(args);
                    }
                    return chain.proceed();
                });
            } catch (Throwable failure) { Log.w(TAG, "NATIVE_COEX AP preparation adaptation unavailable (27391)", failure); }
        } else {
            try {
                // 60715 (byo) / 90343 (byz) combine Aware-attached(false), Direct-active(false), AP-down(true), and STA state in a(5 args).
                // Verified from bytecode: if-nez (arg0==false), if-nez (arg1==false), if-eqz (arg2==true).
                Method coexist = loader.loadClass(v90343 ? "byz" : "byo").getDeclaredMethod("a",
                        Object.class, Object.class, Object.class, Object.class, Object.class);
                entry.hook(coexist).intercept(chain -> {
                    if (hotspotCoexistenceReady()
                            && Boolean.FALSE.equals(chain.getArg(0))
                            && Boolean.FALSE.equals(chain.getArg(1))
                            && Boolean.FALSE.equals(chain.getArg(2))) {
                        entry.log(Log.INFO, TAG, "NATIVE_COEX retaining active AP with ready Ch"
                                + (activeChannel != 0 ? activeChannel : selectedChannel())
                                + " lease" + (v90343 ? " (90343)" : " (60715)"));
                        Object[] args = chain.getArgs().toArray();
                        args[2] = Boolean.TRUE;
                        return chain.proceed(args);
                    }
                    return chain.proceed();
                });
            } catch (Throwable failure) { Log.w(TAG, "NATIVE_COEX AP preparation adaptation unavailable", failure); }
            installAutojoinHook(entry);
            try {
                // Allow Mosey 60715/90343 to initialize on MTK D2D (WIFI_FEATURE_D2D_WHEN_INFRA_STA_DISABLED)
                // even when the Android Wi-Fi toggle is turned OFF, instead of suspending forever.
                Class<?> wifiWaitCls = loader.loadClass(v90343 ? "bvs" : "bvm");
                Class<?> contCls = loader.loadClass(v90343 ? "due" : "dqd");
                Method waitWifiOn = wifiWaitCls.getDeclaredMethod("a",
                        WifiManager.class, Context.class, contCls);
                Method disconnectWifi = wifiWaitCls.getDeclaredMethod("b",
                        WifiManager.class, Context.class, contCls);
                Object unit = loader.loadClass(v90343 ? "dsr" : "doq").getField("a").get(null);
                entry.hook(waitWifiOn).intercept(chain -> {
                    if (ownsSession()) {
                        entry.log(Log.INFO, TAG, "NATIVE_LEASE bypassed Wi-Fi-enabled wait (wifi="
                                + isWifiEnabled() + " awdl=" + selectedChannel() + ")");
                        return unit;
                    }
                    return chain.proceed();
                });
                entry.hook(disconnectWifi).intercept(chain -> {
                    if (ownsSession()) {
                        entry.log(Log.INFO, TAG, "NATIVE_LEASE skipped blocking Wi-Fi disconnect (staFreq="
                                + connectedWifiFrequency() + " awdl=" + selectedChannel() + ")");
                        return unit;
                    }
                    return chain.proceed();
                });
            } catch (Throwable failure) { Log.w(TAG, "60715 Wi-Fi wait/disconnect guard unavailable", failure); }
        }
        entry.log(Log.INFO, TAG, "NATIVE_PREPARE preserving stock startup and completion");
        if (!version27391) {
            try {
                for (var constructor : loader.loadClass(v90343 ? "eoe" : "ejz").getDeclaredConstructors()) {
                    entry.hook(constructor).intercept(chain -> {
                        String host = (String) chain.getArg(0);
                        if (ownsSession() && host != null && host.toLowerCase(java.util.Locale.ROOT).startsWith("fe80:")) {
                            Object[] args = chain.getArgs().toArray();
                            args[args.length - 1] = new java.net.ProxySelector() {
                                @Override public java.util.List<java.net.Proxy> select(java.net.URI uri) {
                                    return java.util.Collections.singletonList(java.net.Proxy.NO_PROXY);
                                }
                                @Override public void connectFailed(java.net.URI uri, java.net.SocketAddress address,
                                        java.io.IOException failure) { Log.w(TAG, "Native peer connection failed", failure); }
                            };
                            return chain.proceed(args);
                        }
                        return chain.proceed();
                    });
                }
                Method stop = loader.loadClass("com.google.android.moseyservice.IMoseyService$Stub$Proxy")
                        .getDeclaredMethod("stop", loader.loadClass("com.google.android.moseyservice.StopMoseyParam"));
                entry.hook(stop).intercept(chain -> {
                    if (ownsSession() && !Boolean.TRUE.equals(INTERNAL_STOP.get())) return null;
                    return chain.proceed();
                });
            } catch (Throwable failure) { Log.w(TAG, "60715 native stop guard unavailable", failure); }
        }
        if (version27391) {
            for (String[] spec : new String[][]{{"buj", "bum"}, {"cmr", "cmu"}}) {
                try {
                    Method stop = loader.loadClass(spec[0]).getDeclaredMethod("c", loader.loadClass(spec[1]));
                    String name = spec[0];
                    entry.hook(stop).intercept(chain -> {
                        if (ownsSession() && !Boolean.TRUE.equals(INTERNAL_STOP.get())) {
                            Log.i(TAG, "NATIVE_LEASE suppress stop RPC " + name + ".c while requested");
                            return null;
                        }
                        return chain.proceed();
                    });
                    Log.i(TAG, "NATIVE_LEASE installed stop guard " + name + ".c");
                } catch (Throwable failure) {
                    Log.w(TAG, "NATIVE_LEASE stop guard unavailable " + spec[0], failure);
                }
            }
        }
        HandlerThread worker = new HandlerThread("OShareNativeLease");
        worker.start();
        Handler handler = new Handler(worker.getLooper());
        leaseHandler = handler;
        try {
            Context context = HostContext.get();
            if (context != null) {
                IntentFilter filter = new IntentFilter();
                filter.addAction("android.net.wifi.WIFI_AP_STATE_CHANGED");
                filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
                // Android may delay these while Mosey is cached; the poll then notices the screen.
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                context.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent intent) {
                        if (intent == null) return;
                        String action = intent.getAction();
                        if ("android.net.wifi.WIFI_AP_STATE_CHANGED".equals(action)) {
                            int state = intent.getIntExtra("wifi_state", -1);
                            boolean active = state == WIFI_AP_STATE_ENABLING || state == WIFI_AP_STATE_ENABLED;
                            if (active != softApBroadcastActive) {
                                softApBroadcastActive = active;
                                Log.i(TAG, "NATIVE_LEASE WIFI_AP_STATE_CHANGED state=" + state + " active=" + active);
                            }
                            handler.post(() -> {
                                try { reconcile(); }
                                catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE AP reconcile failed", failure); }
                            });
                        } else if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)) {
                            handler.post(() -> {
                                try { reconcile(); }
                                catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE Wi-Fi reconcile failed", failure); }
                            });
                        } else {
                            handler.post(NativeNetworkLease::reconcileSafely);
                        }
                    }
                }, filter, Context.RECEIVER_EXPORTED);
            }
        } catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE Wi-Fi/AP broadcast receiver unavailable", failure); }
        watchWifiConnection(handler);
        handler.post(new Runnable() {
            @Override public void run() {
                reconcileSafely();
                handler.postDelayed(this, 2000);
            }
        });
    }

    /**
     * React to Wi-Fi joining or leaving a network without waiting for the next poll. Broadcasts
     * are not used because Android may delay them while Mosey is cached. The poll still covers
     * roaming and a failed registration.
     */
    private static void watchWifiConnection(Handler handler) {
        try {
            NetworkRequest wifi = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
            HostContext.get().getSystemService(ConnectivityManager.class).registerNetworkCallback(wifi,
                    new ConnectivityManager.NetworkCallback() {
                        @Override public void onAvailable(Network network) { reconcileSafely(); }
                        @Override public void onLost(Network network) { reconcileSafely(); }
                    }, handler);
        } catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE Wi-Fi connection callback unavailable", failure); }
    }

    private static void reconcileSafely() {
        try { reconcile(); }
        catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE reconciliation failed", failure); }
    }

    static synchronized void request() {
        requested = true;
        reconcile();
        long deadline = SystemClock.elapsedRealtime() + 6000;
        while (enabled() && !screenHold && !realSessionReady()
                && SystemClock.elapsedRealtime() < deadline) {
            try { Thread.sleep(100); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
            reconcile();
        }
        if (Entry.instance != null) Entry.instance.log(Log.INFO, TAG,
                "NATIVE_LEASE admission ready=" + realSessionReady()
                        + " channel=" + activeChannel + " wifi=" + isWifiEnabled());
    }

    private static boolean realSessionReady() {
        if (!ownsSession() || client == null) return false;
        if (activeChannel == 0 || activeChannel != selectedChannel()) return false;
        try {
            IBinder service = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("checkService", String.class).invoke(null, SERVICE);
            NetworkInterface iface = NetworkInterface.getByName("mosey0");
            if (service == null || !service.isBinderAlive() || iface == null || !iface.isUp()
                    || iface.getInterfaceAddresses().isEmpty()) return false;
            ConnectivityManager manager = HostContext.get().getSystemService(ConnectivityManager.class);
            for (Network network : manager.getAllNetworks()) {
                LinkProperties properties = manager.getLinkProperties(network);
                if (properties != null && "mosey0".equals(properties.getInterfaceName())) return true;
            }
        } catch (Throwable failure) { Log.w(TAG, "NATIVE_PREPARE lease readiness failed", failure); }
        return false;
    }

    private static synchronized void reconcile() {
        if (!requested) return;
        if (!enabled()) {
            releaseDaemonLocked("disabled");
            screenHold = false;
            endScreenPauseLocked("disabled");
            requested = false;
            wifiOffYielded = false;
            return;
        }
        wifiOffYielded = false;
        if (pauseForScreenLocked()) return;
        try {
            NetworkInterface network = NetworkInterface.getByName("mosey0");
            if (client != null && network != null && network.isUp()) {
                int desired = selectedChannel();
                if (desired != activeChannel) {
                    if (ProviderApi.isTransferBusy()) {
                        logBusyDefer("channel_switch " + activeChannel + "->" + desired);
                        return;
                    }
                    // Protect SoftAP (both 2.4 GHz and 5 GHz) immediately; debounce normal Wi-Fi STA band shifts.
                    if (!isSoftApActive()) {
                        long now = SystemClock.elapsedRealtime();
                        if (pendingChannel != desired) {
                            pendingChannel = desired;
                            pendingChannelSince = now;
                            Handler handler = leaseHandler;
                            if (handler != null) {
                                handler.postDelayed(NativeNetworkLease::reconcileSafely, SWITCH_DEBOUNCE_MS);
                            }
                            return;
                        }
                        if (now - pendingChannelSince < SWITCH_DEBOUNCE_MS) return;
                    }
                    pendingChannel = 0;
                    switchChannelLocked(activeChannel, desired);
                    return;
                }
                pendingChannel = 0;
                endScreenPauseLocked("interface up");
                try { NativeNetworkRegistration.reconcile(network); }
                catch (Throwable failure) { Log.w(TAG, "NATIVE_NETWORK registration failed; keeping native lease", failure); }
                return;
            }
            IBinder service = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("checkService", String.class).invoke(null, SERVICE);
            if (service == null || !service.isBinderAlive()) {
                client = null;
                activeChannel = 0;
                long now = SystemClock.elapsedRealtime();
                if (now - lastMissingLog > 15000) {
                    lastMissingLog = now;
                    Log.w(TAG, "NATIVE_LEASE waiting for daemon service");
                }
                return;
            }
            ClassLoader loader = ProviderHolder.loader();
            boolean legacy = Mosey27391.supported(loader);
            boolean v90343 = Mosey90343.supported(loader);
            Object active = loader.loadClass(legacy ? "ro" : (v90343 ? "sh" : "sa"))
                    .getDeclaredMethod(legacy ? "z" : (v90343 ? "s" : "o")).invoke(null);
            if (active == null) return;
            int channel = selectedChannel();
            client = active;
            startClient(active, channel);
            activeChannel = channel;
            Log.i(TAG, "NATIVE_LEASE start accepted channel=" + channel
                    + " wifi=" + isWifiEnabled() + " staFreq=" + connectedWifiFrequency()
                    + " softAp5Ghz=" + isSoftAp5GhzActive());
            NetworkInterface started = waitForMoseyInterfaceUp(2500);
            if (started != null) {
                try { NativeNetworkRegistration.reconcile(started); }
                catch (Throwable failure) { Log.w(TAG, "NATIVE_NETWORK initial registration failed", failure); }
                endScreenPauseLocked("started");
            }
        } catch (Throwable failure) {
            client = null;
            activeChannel = 0;
            Log.w(TAG, "NATIVE_LEASE start failed", failure);
        }
    }

    /** Only a session on Ch 6 because of a 5 GHz connection gains from the fast channel. */
    static boolean canBorrowFastChannel() {
        return ownsSession() && client != null && explicitChannel() == 0 && activeChannel == 6
                && fastChannel() != 6 && !isDisconnect5gMode() && !isSoftApActive()
                && connectedWifiFrequency() >= 5150;
    }

    /** Returns false if nothing changed. The caller must not be on the bridge worker. */
    static synchronized boolean borrowFastChannel(Runnable claim) {
        if (!canBorrowFastChannel()) return false;
        claim.run();
        return switchToSelectedLocked();
    }

    static synchronized void returnFastChannel() { switchToSelectedLocked(); }

    private static boolean switchToSelectedLocked() {
        int desired = selectedChannel();
        // Without a client the regular reconciliation restarts the session.
        if (client == null || desired == activeChannel) return false;
        pendingChannel = 0;
        switchChannelLocked(activeChannel, desired);
        return true;
    }

    /** Notice a finished fast send now; the usual debounce lets the connection close first. */
    static void recheck() {
        Handler handler = leaseHandler;
        if (handler != null) handler.post(NativeNetworkLease::reconcileSafely);
    }

    private static void switchChannelLocked(int previous, int desired) {
        Log.i(TAG, "NATIVE_LEASE atomic channel switch start " + previous + " -> " + desired
                + " (staFreq=" + connectedWifiFrequency() + " softAp5Ghz=" + isSoftAp5GhzActive() + ")");
        ReceiveController.suspendForChannelSwitch();
        try {
            NativeNetworkRegistration.release();
            stopClientInternal(client);
            waitForMoseyInterfaceDown(2000);
            startClient(client, desired);
            activeChannel = desired;
            NetworkInterface iface = waitForMoseyInterfaceUp(3000);
            if (iface != null) {
                NativeNetworkRegistration.reconcile(iface);
            }
            Log.i(TAG, "NATIVE_LEASE atomic channel switch done " + previous + " -> " + desired
                    + " ifaceUp=" + (iface != null));
        } catch (Throwable failure) {
            client = null;
            activeChannel = 0;
            Log.w(TAG, "NATIVE_LEASE atomic channel switch failed " + previous + " -> " + desired, failure);
        } finally {
            ReceiveController.resumeAfterChannelSwitch();
        }
    }

    private static void releaseDaemonLocked(String reason) {
        NativeNetworkRegistration.release();
        Object old = client;
        client = null;
        activeChannel = 0;
        pendingChannel = 0;
        if (old != null) {
            try { stopClientInternal(old); }
            catch (Throwable failure) { Log.w(TAG, "NATIVE_LEASE release failed (" + reason + ")", failure); }
        }
        waitForMoseyInterfaceDown(1500);
        Log.i(TAG, "NATIVE_LEASE released reason=" + reason);
    }

    private static void stopClientInternal(Object active) throws Throwable {
        if (active == null) return;
        boolean legacy = Mosey27391.supported(ProviderHolder.loader());
        INTERNAL_STOP.set(true);
        try {
            active.getClass().getMethod(legacy ? "b" : "c").invoke(active);
        } finally {
            INTERNAL_STOP.remove();
        }
    }

    private static void startClient(Object active, int channel) throws Throwable {
        ClassLoader loader = ProviderHolder.loader();
        boolean legacy = Mosey27391.supported(loader);
        boolean v90343 = Mosey90343.supported(loader);
        // Ensure cached country code exists on a fresh daemon so wondertap_init never fails with flags=0x7.
        String country = deviceCountry(HostContext.get());
        updateCountry(active, legacy, country);
        byte[] config = legacy ? null
                : DiscoveryChannels.buildStartMoseyConfig(channel, connectedWifiFrequency());
        Method start = active.getClass().getMethod(legacy ? "d" : (v90343 ? "e" : "f"),
                int[].class, IBinder.class, byte[].class);
        try { start.invoke(active, new int[]{channel}, TOKEN, config); }
        catch (java.lang.reflect.InvocationTargetException rejected) {
            if (WifiCountry.FALLBACK.equals(country)) throw rejected;
            // Never lose sharing because the driver refuses a local regulatory domain.
            Log.w(TAG, "NATIVE_COUNTRY " + country + " rejected; retrying with " + WifiCountry.FALLBACK, rejected);
            updateCountry(active, legacy, WifiCountry.FALLBACK);
            start.invoke(active, new int[]{channel}, TOKEN, config);
        }
    }

    /**
     * Mosey turns off Android's global auto-join for as long as its session runs. The module
     * keeps that session up permanently, so the phone would never rejoin a saved network.
     */
    private static void installAutojoinHook(Entry entry) {
        try {
            Method autojoin = WifiManager.class.getMethod("allowAutojoinGlobal", boolean.class);
            entry.hook(autojoin).intercept(chain -> {
                if (Boolean.TRUE.equals(chain.getArg(0)) || isDisconnect5gMode()) return chain.proceed();
                Log.i(TAG, "NATIVE_LEASE kept Wi-Fi auto-join enabled");
                return chain.proceed(new Object[]{true});
            });
        } catch (Throwable failure) {
            Log.w(TAG, "Wi-Fi auto-join hook unavailable", failure);
        }
    }

    private static String deviceCountry(Context context) {
        String wifi = null;
        try { wifi = (String) WifiManager.class.getMethod("getCountryCode").invoke(wifiManager()); }
        catch (Throwable unavailable) { /* Hidden API; optional. */ }
        return WifiCountry.select(locationCountry(context), wifi);
    }

    /**
     * Country of the mobile network or SIM, or empty. The Wi-Fi driver is not used: without
     * either it reports a factory default. The last known value survives a missing network.
     */
    private static String locationCountry(Context context) {
        try {
            var telephony = context.getSystemService(android.telephony.TelephonyManager.class);
            String country = WifiCountry.known(telephony.getNetworkCountryIso(), telephony.getSimCountryIso());
            if (!country.isEmpty()) lastCountry = country;
        } catch (Throwable unavailable) { /* No telephony, or it is restarting. */ }
        return lastCountry;
    }

    private static int fastChannel() {
        return DiscoveryChannels.fastChannel(locationCountry(HostContext.get()));
    }

    private static void updateCountry(Object active, boolean legacy, String country) {
        try {
            active.getClass().getMethod(legacy ? "c" : "d", String.class, byte[].class)
                    .invoke(active, country, new byte[0]);
            Log.i(TAG, "NATIVE_COUNTRY " + country);
        } catch (Throwable failure) { Log.w(TAG, "NATIVE_COUNTRY update failed: " + country, failure); }
    }

    private static boolean isMoseyInterfaceUp() {
        try {
            NetworkInterface iface = NetworkInterface.getByName("mosey0");
            return iface != null && iface.isUp();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void waitForMoseyInterfaceDown(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!isMoseyInterfaceUp()) return;
            try { Thread.sleep(100); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
        }
    }

    private static NetworkInterface waitForMoseyInterfaceUp(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                NetworkInterface iface = NetworkInterface.getByName("mosey0");
                if (iface != null && iface.isUp() && !iface.getInterfaceAddresses().isEmpty()) {
                    return iface;
                }
            } catch (Throwable ignored) {}
            try { Thread.sleep(100); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return null; }
        }
        return null;
    }

    private static void logBusyDefer(String action) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastBusyDeferLog > 5000) {
            lastBusyDeferLog = now;
            Log.i(TAG, "NATIVE_LEASE deferring " + action + " while transfer active");
        }
    }
}
