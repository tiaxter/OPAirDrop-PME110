# OPAirDrop PME110

Author / PME110 adaptation maintainer: **[weijuns](https://github.com/weijuns)**

An integrated AirDrop module for the OPPO PME110 / MT6993, connecting the system sharing service with Mac.
This project is based on **TimelessU / Weverses' [OPAirDrop](https://github.com/Weverses/OPAirDrop)**,
preserving the upstream Git history, license, and original author notices. Thanks to the original author
for the bridge, send/receive UI, and WebUI.

## One sharing module

In KernelSU it is shown as **OPAirDrop PME110**, with module ID `opairshare_pme110`.
It takes over the sharing-related functionality of the following three modules:

| Old module | Merged functionality |
| --- | --- |
| Unlock CN GMS (`com.fei_ke.unlockcngms`) | Mainland China GMS feature configuration filtering |
| vivo Mosey PME110 (`mosey_pme110`) | Validates the local Mosey system-app layer, permissions, and VINTF; supports installed 27391 / 60715 |
| Mosey Stack PME110 (`mosey_stack_pme110`) | Stock MTK services, lifecycle, settings, and WebUI |

It also ships and manages the OShare / Mosey LSPosed bridge APK, the exact-kernel Wonder binding module,
and the discovery keep-alive script. The bridge still appears in the LSPosed list; that is how the
framework works, and it does not need to be downloaded or maintained separately.
**Zygisk, LSPosed, and a system-mount tool are still dependencies and are not part of these three merged modules.**

## Current validation scope

- PME110, MT6993, Android 17.
- **Supported Mosey versions**: `27391`, `60715`, `90343` (`v1.1.11+` includes built-in version validation and an error circuit breaker; on an unsupported version it stops the daemon automatically and shows an error on the WebUI home page).
- On the new kernel session, service registration, bidirectional discovery, and real transfers have been confirmed; 1 MiB and 128 MiB files passed bidirectional verification, with 128 MiB phone → Mac measured at about 12.27 MB/s (Ch 149).
- Local Binder compatibility for 60715 is provided by the bundled `libmosey_local_service.so`; 27391 does not load this shim.
- **Full automatic installation after a reboot and long-term stability still need validation on a device with persistent root**; success in the current running session is not equivalent to cold-boot acceptance.
- The beta WebUI calculates the send/receive rate from the `mosey0` byte counters between two consecutive samples, including discovery and protocol traffic. After a counter reset or interface re-creation it resamples, and file transfer history is not recorded yet.

### Mosey and Play services version requirements

| Component | Supported / required version | Notes |
| --- | --- | --- |
| **Mosey `27391`** | `1.0.927074190` | Corresponds to old kernel `6.12.69-android16-6-g242e1a07f878-ab15865446-4k` |
| **Mosey `60715`** | `1.0.980159239` | Corresponds to new kernel `6.12.69-android16-6-gb1d12d482d76-ab16966461-4k` (compatible; included in earlier full packages) |
| **Mosey `60715` / `90343`** | Same as above / see below | Corresponds to kernel `6.12.69-android16-6-g5fd39602326e-ab16372235-4k` (new in this branch; real device uses `90343`, bidirectional send/receive confirmed) |
| **Mosey `90343`** | `1.0.1019059359` | **Default bundled version in the current full package** (`v1.1.12+` mounts and locks it by default; supported since `v1.1.11+`) |
| **Google Play services (GMS)** | No hardcoded version limit (tested with `26.49.34` / `264934035`) | The module does not pin a specific GMS version; it only relies on the Mainland China GMS feature unlock (filter configuration bundled). System base tested with `26.45.31` / `264531035`. Actual compatibility depends on the `versionCode` of `com.google.android.mosey` above. |

> When the full package is flashed, Mosey is automatically locked to the bundled `90343` (if the phone was previously auto-updated by the Play Store to an unsupported version, it first tries `pm uninstall-system-updates com.google.android.mosey` to roll back before installing again). If the Play Store updates it to an unsupported version at runtime, the daemon stops automatically and shows an error in the WebUI; you can also run manually:
> ```sh
> pm uninstall-system-updates com.google.android.mosey
> ```

This is a **migration build** for a specific device and an initialized Mosey environment, not a universal
MTK module or a one-click installer for a brand-new device. It does not include a root escalation tool;
temporary root disappears after reboot, and the installer does not reboot the device.

## Installation and upgrades

1. Make sure **Zygisk, LSPosed, and a system-mount meta-module** (such as Hybrid Mount) are installed and enabled.
   > The full release package bundles the verified Mosey `90343` splits and MTK stock runtime, so it can be installed directly on a fresh device.
   > If switching from an upstream version, the bridge APK uses a different signature; uninstall `com.tlsu.oshareairdrop` before installing.
   > The vendor-less `-migration.zip` is only for migration upgrades on devices that already have the Mosey / MTK runtime.
2. Install this project's full release package `OPAirDrop-PME110-v<version>.zip` in KernelSU (for example `OPAirDrop-PME110-v1.2.0.zip`).
3. The installer automatically validates the device and kernel, installs and locks the bundled Mosey `90343` (if it was previously auto-updated by the Play Store to an unsupported version, it rolls back before installing), prepares the permission allowlist and GMS configuration, and automatically grants Mosey the required runtime permissions (reconfirmed on every boot).
4. The three old modules and the bridge APK are backed up to `/data/adb/opairshare_pme110/backups/`, with the path recorded in `latest-backup`.
5. When finished, the old modules are marked as disabled and pending removal; KernelSU completes the replacement on the next soft reboot/boot.
   The current session's mounts, stock services, and loaded drivers remain active and are not interrupted by the installer.

On first install, the flash stage directly preinstalls the bundled OShare bridge and writes both the
OShare and Mosey scopes into LSPosed; only one reboot/soft reboot is needed to load it. If this is skipped
or fails during installation, it is retried automatically after boot.

**When using temporary root, do not reboot immediately for this installation.** The new module's system
mounts and automatic services take effect on a later boot that has root and module-loading conditions.
Re-acquiring temporary root is part of your root environment and is not handled by this project.
Until the new module has taken over, installation success must not be treated as cold-boot validation.

The full release package includes the SHA256-verified Mosey APK / splits, `mosey_server`, and
`libmosey_daemon_ffi.so`; no upstream package needs to be installed beforehand. Vendor files are obtained
only from a pinned upstream Release and are not committed to Git source; when building from source,
`tools/pme110/fetch_bundle.py` downloads and verifies them into `local-inputs/pme110-bundle/`.
The vendor-less `-migration.zip` still verifies or imports from the existing environment; if inputs are
missing, installation stops and keeps the old module.

To cancel a migration that has not yet taken effect, first remove the new module in the manager, then
re-enable the three old modules and cancel their pending removal.
The old Stack's global kill-services uninstall script has been renamed to `uninstall.sh.pre-unify`, and the
original file is also preserved in full in the backup. Do not run this old uninstall script while sending
or receiving; it will kill the new stock services. When restoring, use the backup as the source of truth
and do not unload the active Wonder / WLAN drivers.

## Settings and About

Open the module from a manager that supports KernelSU WebUI to view services, set the device name and
receive location, and read or export logs.

The beta requires updating both the bridge APK and the WebUI together. The "Follow OPPO Share receive scope"
setting is off by default. When enabled, the OShare bridge only accepts new Apple invitations while system
sharing is set to "Everyone (10 minutes)". When switching back to contacts, turning it off, or being unable
to read the scope, pending invitations expire while transfers in progress continue. Quick Share's independent
receiving is controlled by its own settings. This policy only governs bridge receiving; the underlying
service still follows the original PME110 policy.

When an incoming invitation has a complete size estimate, the total is shown. Staged files and final copies
may occupy space simultaneously; if capacity is insufficient, a cleanup prompt is shown. When sharing
troubleshooting information, you can choose "Export sanitized summary", which only writes the module version,
mode, and service status. Raw logs keep a separate export entry.
The About page shows **Author: weijuns**, followed by acknowledgements and sources for the original authors.
Settings are stored in the `Settings.Global` actually read by the bridge, no longer in a separate text file
from the early prototype.

## Speed and network policy

AirDrop's AWDL channel interacts with the phone's own Wi-Fi / hotspot; this module selects the channel
automatically as shown in the table below. **Measured on the phone, not theoretical values.**

> The 5 GHz channel depends on the country/region (mobile network, then SIM): Ch 149 in the table applies
> to China, the US, and others; Italy, most EU countries, the UK, Russia, Turkey, and other regions with
> Apple devices use **Ch 44**.
> Japan or an undetermined country uses Ch 6. The country table comes from Mosey 90343's default
> configuration. Ch 44 has only been verified on one device in Italy.
>
> 🇮🇹 In Italy, AirDrop uses 5 GHz channel 44, not 149: the module chooses automatically based on the country.

| Current phone state | AWDL channel | Measured/expected speed | Notes |
| --- | --- | --- | --- |
| Wi-Fi off, no hotspot | 5GHz Ch 149 | About 10 MB/s (32 MiB phone → Mac measured 10.3 MB/s, Mac → phone about 5 MB/s) | Works with Wi-Fi off; the module bypasses Mosey's wait for Wi-Fi to be enabled |
| Connected to 2.4GHz Wi-Fi | 5GHz Ch 149 | Same as above | Best combination; STA and AWDL are on different bands, so they do not interfere |
| Connected to 5GHz Wi-Fi, policy "Pause 5GHz Wi-Fi during transfers" (**default**) | 5GHz Ch 149 | Same as above | Pauses the phone's 5GHz connection to the router; see below |
| Connected to 5GHz Wi-Fi, policy "Keep 5GHz Wi-Fi connected" | 2.4GHz Ch 6 | About 0.3–1 MB/s | No disconnection, but slow. The slowness is on the Mac side; see below |
| 5GHz hotspot on | 2.4GHz Ch 6 | Slower | A 5GHz hotspot and 5GHz AWDL cannot coexist; AWDL yields automatically |
| 2.4GHz hotspot on | 5GHz Ch 149 | Same as "Wi-Fi off" | Different bands, can coexist |

### What does "Pause 5GHz Wi-Fi during transfers" mean?

Setting location: WebUI → Settings → 5GHz Wi-Fi transfer policy. This is the default.

- **Only affects the phone connecting to a router's 5GHz Wi-Fi** (phone as client), pausing auto-join via `cmd wifi start-restricting-auto-join-to-subscription-id`.
- **Does not affect the phone hotspot**: if the hotspot is on and a Mac or watch is connected to the phone hotspot, they will not be disconnected.
- Does nothing when the phone is connected to 2.4GHz Wi-Fi.
- When starting a 5GHz hotspot, switching back to "Keep 5GHz Wi-Fi connected", or stopping the module, Wi-Fi auto-connect is restored automatically.
- The policy does not apply only during the few seconds of a file transfer: as long as the module is running and the phone is connected to 5GHz Wi-Fi, it is paused, and the phone will later connect to 2.4GHz or stay disconnected. If you do not want to disconnect 5GHz Wi-Fi, choose "Keep 5GHz Wi-Fi connected", at the cost of a much lower speed.

### Fast sending for large files

When "Keep 5GHz Wi-Fi connected" is selected, sending files larger than 5 MB from the phone temporarily
switches to the 5GHz channel, then automatically switches back to Ch 6 after completion, cancellation, or
failure. It can be disabled on the same WebUI page.

- PME110 measurement (router Ch 36, AWDL Ch 44, 100 MB): phone → Mac 12.4 MB/s.
- Wi-Fi does not disconnect, but the driver must switch between the two channels; during that time the phone's Internet connection is almost unusable.
- Sending from the phone only. When receiving large files, turning the phone's Wi-Fi off is still fastest.

> 🇮🇹 Files over 5 MB sent from the phone use the fast channel without disconnecting Wi-Fi. During sending, the phone's Internet connection almost stops. For receiving, turning Wi-Fi off is still faster.

### Pausing AirDrop while the screen is off

As long as an AWDL session exists, MTK's `mosey_server` continuously uses about half a CPU core (PME110
measurement: 52% with the screen off and no transfer). By default, the session stops 2 minutes after the
screen turns off and resumes automatically when the screen turns on; this can be disabled in WebUI → General.

- While paused with the screen off, Apple devices cannot see the phone; after the screen turns on, it takes a few seconds to reappear.
- It does not pause during an active transfer; the timer restarts after the transfer ends.
- Not applicable when the share entry only selects Quick Share.

> 🇮🇹 The MediaTek radio engine occupies about half a core as long as AirDrop is active. After 2 minutes with the screen off, the session stops and resumes when the screen turns on. It can be disabled in the WebUI under "General".

### Why 2.4GHz Ch 6 is slow

MTK Wonder's physical rate on Ch 6 is not low (HT20 2SS MCS11, about 78 Mbps). The slowness is on the Mac
side: when the Mac itself is connected to 5GHz Wi-Fi, it assigns only 1–3 of 16 time slots to AWDL Ch 6, and
those slots are scattered, causing TCP retransmissions and long waits. This cannot be fixed on the phone side alone.

### Fixed issues

- **A-MSDU packet loss**: MTK Wonder's `wondertap0` supports only MTU 1500; Mosey 60715 enables A-MSDU Jumbo by default, causing all frames larger than 1500 bytes to be dropped. The module fixes `daemon_amsdu=false` in `StartMoseyConfig`.
- **5GHz hotspot invisible**: While AWDL occupies the 5GHz channel, `ap0` stays stuck in `REQING_CHANNEL` and never sends Beacons. Now, when a 5GHz hotspot is detected, AWDL automatically switches to Ch 6, and the hotspot recovers in about 46 ms.
- **Sending stays at "Waiting for recipient" after turning on a 5GHz hotspot**: Mosey 60715's `byo.a` coexistence check was previously bypassed by an incorrect parameter test. It has been fixed according to the bytecode, so sending works with the hotspot on.
- **Cannot connect to a 2.4GHz hotspot**: Previously, when the hotspot frequency could not be read, it was misjudged as 5GHz, so AWDL did not yield the channel. Now it reads the SoftAP configured band before deciding.
- **Cannot find devices after a soft reboot, phone sluggish**: A soft reboot clears the system mounts for Mosey, downgrading Mosey to a normal app missing permissions such as `BLUETOOTH_PRIVILEGED` and `NETWORK_FACTORY`. The installer generates a privileged system layer from the locally installed Mosey (no download, no vendor APK bundled) and ships permission allowlist XML.
- **Abnormal speed after restarting `mosey_server`**: The NetworkAgent is recreated after the `mosey0` address changes.
- **Mosey `90343` adaptation and error circuit breaker (`v1.1.11`–`v1.1.12`)**: Adds support for the Play Store update `90343` (`1.0.1019059359`), fixes the `ProviderApi.nativeReceiveBusy()` / `receiveExists()` field mappings, and adds built-in version validation and automatic stop circuit breaker on repeated errors in `discovery-guard.sh` (error details are shown on the WebUI home page).
- **Duplicate display of the same Apple device (`v1.1.13`)**: `OShareBridge` adds physical-device deduplication (preferring `deviceId`, falling back to `name + model + type`) without replacing records that are currently transferring.
- **`send returned 13` stale-target error (`v1.1.14`)**: When `Mosey` returns `13` (active controller not found), the stale target is automatically removed from the list and the message "Device state expired, please try again later" is shown.
- **Cold-start handshake storm and unstable first discovery after opening (`v1.1.17`–`v1.1.19`)**: `BridgeMessenger` now reuses a singleton `server` `Messenger` and deduplicates repeated `attach()` calls; every time sharing is opened it forces `discover_start`, and after channel startup it debounces and resends discovery pulses after `600ms`. After `mosey` is ready, opening the share panel discovers devices in about `0.26–0.54s`.

### KernelSU "Kernel umount"

On a PME110 running kernel `ab16372235` (KernelSU-Next + Hybrid Mount), Mosey once crashed at startup with
a `NullPointerException` in `GraphicsEnvironment.queryAngleChoice`: "Kernel umount" hid the module-mounted
APKs from Mosey. Disabling umount for Mosey only stopped the crash (verified on one device only). The module
now automatically sets this exception for Mosey on every boot without affecting the global option or other
apps; it requires KernelSU-Next with `ksud profile get/set` support, otherwise manually disable "Umount
modules" for Mosey in the manager.

> 🇮🇹 **Note:** with KernelSU-Next, "Kernel umount" hid the APKs mounted by the module from Mosey and made it
> crash (`NullPointerException` in `GraphicsEnvironment.queryAngleChoice`). With the exception for Mosey only,
> the crash no longer occurred (verified on a single phone). The module now sets it automatically on every boot
> without touching the global option or other apps. It requires a `ksud` with `profile get/set`; otherwise set
> it manually in the manager by disabling "Umount modules" for Mosey.

### Language and Wi-Fi country code

- The text shown by the bridge in OShare / Mosey follows the system language, covering the 26 translations provided by ColorOS, falling back to English for the rest (Uyghur and Tibetan use Simplified Chinese; Cape Verdean Creole uses Portuguese).
  Translations are in `Translations.java` and have not been reviewed by native speakers; corrections are welcome. The WebUI uses the same language rules, with translations in `webui/src/translations.ts` (also unreviewed; the open-source license page only has Chinese and English); installer scripts and logs are still in Chinese for now.
- The AWDL country code comes from the mobile network, then the SIM card, then the Wi-Fi driver; if none is available, `CN` is used. If the daemon rejects that country code, it automatically retries with `CN`.

> 🇮🇹 **Note:** the bridge's text follows the system language; the Wi-Fi country comes from the mobile network, SIM, or Wi-Fi driver, with `CN` as a fallback.
> The WebUI also follows the system language. Installation messages and logs remain in Chinese for now.

### Usage notes

- Keep the phone's **Bluetooth on**. Wi-Fi can be on or off.
- During the first **20–30 seconds** after a soft reboot, `mosey` is performing initial cold-start initialization; opening sharing during this time may temporarily fail to find devices (without showing an error); wait until it is ready, then opening it shows devices instantly.
- The existence of the underlying `mosey0` or the UI discovering a Mac does not mean the sending conditions are met; rely on actual send/receive results.
- When other Macs are nearby, they may become the AWDL master and compress Ch 149 time slots, so startup may occasionally be slow for a few seconds, recovering once the transfer starts.
- Soft reboot (KernelSU) can be used; **do not reboot the whole phone**, as temporary root will be lost.
- **Full acceptance after a cold boot (whole-device reboot and re-acquiring root) has not been completed yet**; this still needs validation on a device with persistent root.

Mac receive prompts are shown by macOS. In testing, a status-bar utility affected the prompt; closing that
utility restored the receive popup. Do not replace the phone driver based on this.

## Build

The source includes the complete bridge Java project, WebUI, installer scripts, and MTK binding source;
private keys and device inputs are not committed.
Requires JDK 21, Android SDK Platform 36 / Build Tools 37.0.0, Node.js, and npm.

```sh
cd webui
npm ci
npm run check
npm run build
cd ..
cp -R webui/dist/. module/webroot/

# Point to your own private key and password file; never commit the private key.
export OPAIR_KEYSTORE=/absolute/private/release.p12
export OPAIR_PASSWORD_FILE=/absolute/private/release.password
export OPAIR_LINEAGE="$PWD/tools/pme110/signing-lineage.bin"
python3 tools/pme110/build.py bridge
python3 tools/pme110/check_runtime.py module/companion/OShareAirDrop.apk
# Connect a test phone and run uncached send/receive resolution:
python3 tools/pme110/smoke_android.py

# Build the exact-kernel bindings per kernel/mtk-pme110/README.md and place them in
# module/kernel/15865446/, module/kernel/16966461/, and module/kernel/16372235/.
python3 tests/pme110/test_migration.py

# Download and verify Mosey 90343 / mosey_server / libmosey_daemon_ffi.so from upstream v1.1.20
python3 tools/pme110/fetch_bundle.py

# Build a directly flashable full package (with vendor runtime), output build/OPAirDrop-PME110-v<version>.zip
python3 tools/pme110/build.py package-full

# If you only need the vendor-less migration package:
python3 tools/pme110/build.py package
```

Dependency versions and SHA256 values are pinned in `tools/pme110/build.py`. The bridge is compiled from
source; it no longer replaces the DEX of an existing APK.
Official releases use weijuns's independent signature, and the public certificate lineage allows upgrading
from early experimental signatures; the lineage does not contain the private key.
Other maintainers need their own signature and must clear `OPAIR_LINEAGE` or provide their own valid rotation
lineage; this repository's lineage only applies to weijuns's release private key. Without a matching signature
or valid rotation lineage, the APK from this project cannot be installed as an update over an existing one.

Legacy Qualcomm code and documentation are retained as upstream reference and are not included in the PME110
migration package. See [UPSTREAM-README.md](docs/UPSTREAM-README.md) for the original documentation; this
branch's README and `tools/pme110/` are authoritative.

## Acknowledgements and licenses

- **TimelessU / Weverses — [OPAirDrop](https://github.com/Weverses/OPAirDrop)**: original project, OShare bridge, receive UI, and WebUI.
- **34306 — [AirDropVivoCN](https://github.com/34306/AirDropVivoCN)**: early research, deployment, and Wonder runtime binding ideas.
- **fei-ke — [Unlock CN GMS](https://github.com/fei-ke/unlock-cn-gms)**: Mainland China GMS unlock solution; this branch follows OPAirDrop's feature-filtering implementation and credits the source.
- **thelok1s / mosey-extended, FeelLiao / mosey-bada**, and other upstream researchers: deployment and service integration references.
- **libxposed / LSPosed, LuckyPray / DexKit, Vue, miuix-vue, KernelSU**: runtime and build dependencies.

Userspace adaptation and scripts are under GPL-3.0-only; kernel bindings are under GPL-2.0-only; other files
retain their original licenses. Vendor components do not become GPL because this project is open source.
See [LICENSE](LICENSE), [LICENSING.md](LICENSING.md), and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
for details. This project is not officially affiliated with or endorsed by Apple, Google, or OPPO / Oplus.
