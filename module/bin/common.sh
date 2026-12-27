#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
MODDIR=${MODDIR:-/data/adb/modules/opairshare_pme110}
STATE=${STATE:-/data/adb/opairshare_pme110}
EXPECTED_KERNEL=6.12.69-android16-6-g242e1a07f878-ab15865446-4k
EXPECTED_MOSEY=27391
BUNDLED_MOSEY=90343
SUPPORTED_MOSEY_VERSIONS="27391 60715 90343"
KERNEL_MODULE=$MODDIR/kernel/15865446/mtk_wonder_bind.ko
case $(uname -r) in
    6.12.69-android16-6-gb1d12d482d76-ab16966461-4k)
        EXPECTED_KERNEL=6.12.69-android16-6-gb1d12d482d76-ab16966461-4k
        EXPECTED_MOSEY=60715
        KERNEL_MODULE=$MODDIR/kernel/16966461/mtk_wonder_bind.ko
        ;;
    6.12.69-android16-6-g5fd39602326e-ab16372235-4k)
        EXPECTED_KERNEL=6.12.69-android16-6-g5fd39602326e-ab16372235-4k
        EXPECTED_MOSEY=60715
        KERNEL_MODULE=$MODDIR/kernel/16372235/mtk_wonder_bind.ko
        ;;
esac
active_mosey_version() {
    cmd package list packages --show-versioncode --user 0 com.google.android.mosey 2>/dev/null |
        awk '$1=="package:com.google.android.mosey" && $2~/^versionCode:[0-9]+$/ {sub(/^versionCode:/,"",$2); print $2; exit}'
}
mosey_version_supported() {
    _ver=${1:-}
    [ -n "$_ver" ] || return 1
    case " $SUPPORTED_MOSEY_VERSIONS " in
        *" $_ver "*) return 0 ;;
        *) return 1 ;;
    esac
}
# default-permissions only applies on first boot or a build upgrade, so an
# already provisioned phone needs explicit grants for the same permission list.
# Failures are retried at boot: an overlay-only Mosey is not registered yet
# while the module is being installed.
grant_mosey_permissions() {
    grant_xml=$MODDIR/privapp/etc/default-permissions/default-permissions-opairshare-mosey.xml
    grant_list=$(sed -n 's/.*<permission name="\([A-Za-z0-9_.]*\)".*/\1/p' "$grant_xml" 2>/dev/null)
    grant_failed=
    for grant_name in $grant_list; do
        grant_output=$(/system/bin/pm grant --user 0 com.google.android.mosey "$grant_name" 2>&1) || {
            grant_failed="$grant_failed ${grant_name##*.}"
            printf '%s: %s\n' "$grant_name" "$grant_output" >> "$STATE/mosey-install.log"
        }
    done
    if [ -n "$grant_list" ] && [ -z "$grant_failed" ]; then
        rm -f "$STATE/mosey-grants-pending"
        return 0
    fi
    touch "$STATE/mosey-grants-pending"
    return 1
}
DAEMON_SHA=c56a69c00500d3bf91063560e2452b4d6e216ff63b659831b3cae2f01e75d827
FFI_SHA=ec8f58c686046788bacb628793c83c28f7659e524cf23afaf5511bf32af5447a
mkdir -p "$STATE"
chmod 0700 "$STATE"
check_hash() { [ "$(sha256sum "$1" 2>/dev/null | awk '{print $1}')" = "$2" ]; }
compatible() {
    [ "$(getprop ro.product.model)" = PME110 ] &&
    [ "$(getprop ro.board.platform)" = mt6993 ] &&
    [ "$(uname -r)" = "$EXPECTED_KERNEL" ]
}
enabled() { [ ! -e "$MODDIR/disable" ] && [ ! -e "$MODDIR/remove" ]; }
start_daemon() {
    check_hash /data/moapp/mosey_server "$DAEMON_SHA" || return 1
    check_hash /data/moapp/lib64/libmosey_daemon_ffi.so "$FFI_SHA" || return 1
    if [ "$EXPECTED_MOSEY" = 60715 ]; then
        [ -s "$MODDIR/payload/native/libmosey_local_service.so" ] || return 1
        setsid /system/bin/sh -c 'echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null || true; exec env LD_PRELOAD="$1" /data/moapp/mosey_server' sh "$MODDIR/payload/native/libmosey_local_service.so" &
    else
        setsid /system/bin/sh -c 'echo $$ > /sys/fs/cgroup/cgroup.procs 2>/dev/null || true; exec env -u LD_PRELOAD /data/moapp/mosey_server' sh &
    fi
}
# Android shellCommand transfers stdout/stderr FDs to system_server. Private
# module log files cannot be passed through Binder; capture via a pipe first.
run_framework() {
    framework_output=$("$@" 2>&1)
    framework_status=$?
    [ -z "$framework_output" ] || printf '%s\n' "$framework_output"
    return "$framework_status"
}
