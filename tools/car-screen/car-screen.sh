#!/usr/bin/env bash
# Shows Android Auto from a phone in a window here, with Google's Desktop Head Unit. See README.md for the phone's setup.
# Usage: tools/car-screen/car-screen.sh [phone-ip:port] [config.ini]
# No address: the phone on USB. Under WSL with Windows copies of the tools, those are used for both USB and Wi-Fi.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
windows_unit=/mnt/c/desktop-head-unit
windows_adb=/mnt/c/platform-tools/adb.exe

# WSL can't see a USB phone, so when the Windows copies are there, both programs run on Windows.
if [[ -x "$windows_unit/desktop-head-unit.exe" && -x "$windows_adb" ]]; then
    # Not the usual port 5037: with mirrored networking a Linux adb server there would block the Windows one.
    adb=("$windows_adb" -P 5038)
    if ! timeout 5 "${adb[@]}" devices > /dev/null 2>&1; then
        (cd "$(dirname "$windows_adb")" && exec ./adb.exe -P 5038 nodaemon server > /dev/null 2>&1) &
        trap 'kill $! 2>/dev/null' EXIT
        timeout 15 "${adb[@]}" wait-for-any-device 2>/dev/null || true
    fi
    if [[ $# -ge 1 && "$1" == *:* ]]; then
        "${adb[@]}" connect "$1" | tr -d '\r'
        adb+=(-s "$1")
        shift
    else
        adb+=(-d)
    fi
    state="$("${adb[@]}" get-state 2>&1 | tr -d '\r' || true)"
    if [[ "$state" != device ]]; then
        echo "No phone ready: pair it (Wi-Fi) or plug it in and accept the prompt (USB). See README.md. ($state)" >&2
        exit 1
    fi
    "${adb[@]}" forward tcp:5277 tcp:5277 > /dev/null
    echo "If nothing appears, choose \"Start head unit server\" in Android Auto's menu on the phone."
    cp "${1:-$here/swift.ini}" "$windows_unit/car-screen.ini"
    cd "$windows_unit"
    ./desktop-head-unit.exe -c car-screen.ini
    exit
fi

sdk="${ANDROID_HOME:-$HOME/android-sdk}"
adb="$sdk/platform-tools/adb"
unit="$sdk/extras/google/auto/desktop-head-unit"

[[ -x "$unit" ]] || { echo "The simulator isn't installed: sdkmanager \"extras;google;auto\"" >&2; exit 1; }
if ldd "$unit" | grep -q "not found"; then
    echo "The simulator needs two system libraries: sudo apt install libc++1 libc++abi1" >&2
    exit 1
fi

if [[ $# -ge 1 && "$1" == *:* ]]; then
    "$adb" connect "$1"
    shift
fi
mapfile -t phones < <("$adb" devices | awk 'NR > 1 && $2 == "device" { print $1 }')
if [[ ${#phones[@]} -ne 1 ]]; then
    echo "Expected one connected phone, found ${#phones[@]}. Pair it first (README.md), then pass its address: $0 192.168.x.x:port" >&2
    exit 1
fi

# The phone's "head unit server" listens on 5277.
"$adb" -s "${phones[0]}" forward tcp:5277 tcp:5277 > /dev/null
echo "Phone: ${phones[0]}. If nothing appears, choose \"Start head unit server\" in Android Auto's menu on the phone."
config="$(realpath "${1:-$here/swift.ini}")"
cd "$(dirname "$unit")"
exec ./desktop-head-unit -c "$config"
