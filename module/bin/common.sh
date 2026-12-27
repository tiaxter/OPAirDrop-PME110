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
# Called on every boot too: a Mosey mounted by this module can be registered as
# a new package after a reboot, which silently drops all earlier grants.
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
    [ -n "$grant_list" ] && [ -z "$grant_failed" ]
}
# Install split APKs through a session: "pm install-multiple" exists only in adb.
# Output is returned to the caller; pm cannot write to private module logs.
install_mosey_apks() {
    session=$(run_framework /system/bin/pm install-create -r -d --user 0) || { printf '%s\n' "$session"; return 1; }
    session=$(printf '%s\n' "$session" | sed -n 's/.*\[\([0-9][0-9]*\)\].*/\1/p')
    [ -n "$session" ] || { echo 'No install session created'; return 1; }
    for apk in "$1"/*.apk; do
        # system_server cannot read our private files; a pipe crosses Binder safely.
        cat "$apk" | run_framework /system/bin/pm install-write -S "$(wc -c < "$apk" | tr -d ' ')" "$session" "${apk##*/}" - || {
            run_framework /system/bin/pm install-abandon "$session"
            return 1
        }
    done
    run_framework /system/bin/pm install-commit "$session"
}
# Writers append, so truncating in place is safe while the guard or daemon runs.
trim_log() {
    [ -f "$1" ] && [ "$(wc -c < "$1" | tr -d ' ')" -gt "${2:-262144}" ] || return 0
    tail -c 65536 "$1" > "$1.trim" && cat "$1.trim" > "$1"
    rm -f "$1.trim"
}
# KernelSU "umount modules" hides the Mosey APKs mounted by this module from
# Mosey itself, which then crashes at startup. Exempt only Mosey; the global
# setting and every other app keep the user's choice. The profile is tied to
# the app UID, so check it on every boot. Needs ksud with "profile get/set".
KSUD=${KSUD:-/data/adb/ksud}
keep_mosey_mounts() {
    [ -x "$KSUD" ] || return 0
    profile=$("$KSUD" profile get com.google.android.mosey 2>/dev/null) || return 1
    case "$profile" in
        *'"allow_su": true'*) return 0 ;;
        *'"umount_modules": false'*) return 0 ;;
    esac
    printf '%s\n' "$profile" |
        sed -e 's/"use_default": true/"use_default": false/' -e 's/"umount_modules": true/"umount_modules": false/' |
        "$KSUD" profile set - >/dev/null 2>&1 || return 1
    case "$("$KSUD" profile get com.google.android.mosey 2>/dev/null)" in
        *'"umount_modules": false'*) return 0 ;;
    esac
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
