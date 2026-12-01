#!/usr/bin/env bash
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
publish_path="$PWD/build/publish/yariu-win-x64"

dotnet publish Yariu.Windows.csproj --configuration Release --runtime win-x64 \
    --self-contained true -p:EnableWindowsTargeting=true --output "$publish_path"

powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass \
    -File "$(wslpath -w "$PWD/install-local.ps1")" -PublishPath "$(wslpath -w "$publish_path")"
