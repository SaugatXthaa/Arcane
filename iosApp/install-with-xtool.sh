#!/bin/bash
# Zero-re-sign install path — ARCANE on an iPhone via xtool.
#
# WHY THIS EXISTS (Msg 36 request): the v3.20.0 IPA was being silently
# SIGKILLed right after launch when re-signed by on-device signing tools
# (ESign/SideStore class). The kill leaves no exception and no signal — the
# signature of a broken re-sign (page-hash enforcement) or of a
# revoked/failed certificate. This script removes BOTH classes entirely:
# xtool signs the IPA with a development certificate provisioned from YOUR
# OWN Apple ID and installs it over USB. No third-party signer, no shared
# purchased certificate, no on-device patching.
#
# xtool: https://github.com/xtool-org/xtool (official docs https://xtool.sh)
#
# Usage:
#   ./install-with-xtool.sh ARCANE-3.21.0-ios-arm64.ipa
#
# Notes:
#   * Free Apple ID: the signature is valid for 7 days; re-run to refresh.
#   * The VIRGIN IPA (this repo's default packaging) is the right input — it
#     carries zero pre-existing signatures, so xtool provisions and applies
#     a fresh one.
#   * First run only: `xtool setup` walks through Apple ID + 2FA (inside
#     xtool's own prompt; nothing is stored by this script).
#   * After install: Settings > General > VPN & Device Management → trust the
#     developer profile, then launch ARCANE.
set -euo pipefail

IPA="${1:?usage: install-with-xtool.sh <ARCANE-*.ipa>}"
if [ ! -f "$IPA" ]; then
  echo "!! IPA not found: $IPA" >&2
  exit 1
fi

OS="$(uname -s)"

if [ "$OS" = "Linux" ]; then
  # USB device support (usbmuxd) — needed to talk to the iPhone
  if ! command -v usbmuxd >/dev/null 2>&1 && command -v apt-get >/dev/null 2>&1; then
    sudo apt-get install -y usbmuxd libimobiledevice-utils || true
  fi
  if ! command -v xtool >/dev/null 2>&1; then
    echo "▸ downloading xtool AppImage ($(uname -m))"
    curl -fL "https://github.com/xtool-org/xtool/releases/latest/download/xtool-$(uname -m).AppImage" -o /tmp/xtool
    chmod +x /tmp/xtool
    XTOOL=/tmp/xtool
  else
    XTOOL=xtool
  fi
elif [ "$OS" = "Darwin" ]; then
  if ! command -v xtool >/dev/null 2>&1; then
    echo "▸ installing xtool via Homebrew (official tap)"
    brew install xtool-org/tap/xtool
  fi
  XTOOL=xtool
else
  echo "Windows: run this script inside WSL — https://xtool.sh/documentation/xtool/installation-linux" >&2
  exit 1
fi

echo "▸ listing devices (unlock the iPhone and tap Trust when prompted)"
"$XTOOL" devices || true

echo "▸ Apple ID authentication (first run only: Apple ID + password + 2FA)"
"$XTOOL" auth || "$XTOOL" setup

echo "▸ signing with your own Apple ID certificate and installing over USB"
"$XTOOL" install "$IPA"

echo "✓ installed."
echo "  On the iPhone: Settings > General > VPN & Device Management →"
echo "  trust the developer profile, then launch ARCANE."
