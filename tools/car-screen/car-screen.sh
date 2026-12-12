#!/usr/bin/env bash
# Shows Android Auto from a phone in a window here, with Google's Desktop Head Unit. See README.md for the phone's setup.
# Usage: tools/car-screen/car-screen.sh [phone-ip:port] [config.ini]
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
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
