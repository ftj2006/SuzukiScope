#!/usr/bin/env bash
# Builds the probe CLI if needed and runs it from the repo root (output goes to ./probe-out).
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew -q --console=plain :tools:probe:installDist
exec tools/probe/build/install/probe/bin/probe "$@"
