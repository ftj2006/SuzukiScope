#!/usr/bin/env bash
# Starts the Windows COM-to-TCP bridge from WSL (WSL can't open COM ports itself).
# Usage: tools/probe/bridge.sh COM5 [extra com-tcp-bridge.ps1 args]
set -euo pipefail
if [[ $# -lt 1 ]]; then
    echo "Usage: $0 COMx [-Baud 115200] [-TcpPort 35000]" >&2
    exit 2
fi
port="$1"; shift
script="$(wslpath -w "$(cd "$(dirname "$0")" && pwd)/bridge/com-tcp-bridge.ps1")"
exec powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$script" -ComPort "$port" "$@"
