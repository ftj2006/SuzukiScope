#!/usr/bin/env bash
# Starts the Windows COM-to-TCP bridge from WSL (WSL can't open COM ports itself).
# Usage: tools/probe/bridge.sh [COMx] [extra com-tcp-bridge.ps1 args]
# Without COMx it finds the outgoing Bluetooth serial port of the paired vLinker and shows it first.
# Then run `tools/probe/probe.sh check` to confirm the adapter and the car answer before anything else.
set -euo pipefail

find_vlinker_port() {
    # The adapter's outgoing port carries its Bluetooth address in the PnP id; the incoming one is all zeros.
    powershell.exe -NoProfile -Command '
        $dev = Get-PnpDevice -Class Bluetooth | Where-Object { $_.FriendlyName -match "vLinker" } | Select-Object -First 1
        if (-not $dev) { exit 1 }
        $addr = ($dev.InstanceId -split "_")[-1]
        $port = Get-CimInstance Win32_PnPEntity | Where-Object { $_.Name -match "\(COM\d+\)" -and $_.PNPDeviceID -match $addr }
        if (-not $port) { exit 1 }
        "{0}|{1}|{2}" -f ([regex]::Match($port.Name, "COM\d+").Value), $dev.FriendlyName, $addr
    ' | tr -d '\r'
}

if [[ $# -ge 1 && "$1" == COM* ]]; then
    port="$1"; shift
    echo "Using $port as given."
else
    if ! found="$(find_vlinker_port)" || [[ -z "$found" ]]; then
        echo "No paired vLinker with an outgoing COM port found. Pair it in Windows Bluetooth settings," >&2
        echo "or pass the port: $0 COMx" >&2
        exit 1
    fi
    IFS='|' read -r port name addr <<<"$found"
    echo "Adapter: $name ($addr) on $port."
fi

script="$(wslpath -w "$(cd "$(dirname "$0")" && pwd)/bridge/com-tcp-bridge.ps1")"
exec powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$script" -ComPort "$port" "$@"
