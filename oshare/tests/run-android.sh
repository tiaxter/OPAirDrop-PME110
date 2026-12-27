#!/bin/sh
# Uses the production callback code with only the LSPosed logger stubbed out.
set -eu
case "${1:-}" in
    ""|--compile-only) ;;
    *) echo "usage: $0 [--compile-only]" >&2; exit 2 ;;
esac
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
sdk=${OSHARE_ANDROID_SDK:-$HOME/Library/Android/sdk}
work=$(mktemp -d)
remote_jar=/data/local/tmp/oshare-callback-test-$$.jar
remote_cache=/data/local/tmp/oshare-callback-cache-$$
cleanup() {
    rm -rf "$work"
    if [ "${1:-}" != --compile-only ]; then adb shell rm -f "$remote_jar" >/dev/null 2>&1 || true; fi
}
trap 'cleanup "${1:-}"' EXIT
mkdir "$work/classes"
src="$root/app/src/main/java"
api=$root/../local-inputs/api.aar
[ -f "$api" ] || { echo "missing $api: run tools/pme110/build.py bridge first" >&2; exit 1; }
unzip -p "$api" classes.jar > "$work/api.jar"
# The stubs next to the tests win over the real Entry and ReceiveController;
# every other production class is found through the source path.
javac -nowarn -cp "$sdk/platforms/android-36/android.jar:$work/api.jar" -sourcepath "$src" -d "$work/classes" \
    "$root"/tests/android/com/tlsu/oshareairdrop/*.java "$root/tests/TransferHistoryTest.java"
jar cf "$work/classes.jar" -C "$work/classes" .
"$sdk/build-tools/37.0.0/d8" --min-api 35 --lib "$sdk/platforms/android-36/android.jar" --classpath "$work/api.jar" \
    --output "$work/test.jar" "$work/classes.jar"
if [ "${1:-}" = --compile-only ]; then
    echo "Android callback, session, access and handshake harness compiled successfully (not executed)"
    exit 0
fi
adb push "$work/test.jar" "$remote_jar"
adb shell "CLASSPATH=$remote_jar app_process /system/bin com.tlsu.oshareairdrop.TransferCallbackTest $remote_cache"
adb shell "CLASSPATH=$remote_jar app_process /system/bin com.tlsu.oshareairdrop.BridgeAccessTest"
adb shell "CLASSPATH=$remote_jar app_process /system/bin com.tlsu.oshareairdrop.BridgeHandshakeTest"
adb shell "CLASSPATH=$remote_jar app_process /system/bin com.tlsu.oshareairdrop.TransferHistoryTest"
