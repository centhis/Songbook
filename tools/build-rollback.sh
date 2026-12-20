#!/usr/bin/env bash
# Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

# Build the tagged debug app for an in-place update. Never install or touch library data.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
tag=v1.3.0
package=ru.centhis.songbook.debug
certificate=e79e78206f9864b8577048030cd64649fc9d9246b4b1c7e2fc382fa072646071
tools="${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}/build-tools/36.0.0"
commit=$(git rev-parse --verify "refs/tags/$tag^{commit}")
installed=$(adb shell -n dumpsys package "$package" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p')
if [[ ! $installed =~ ^[0-9]+$ ]] || (( installed < 19 || installed >= 2100000000 )); then
    echo "Cannot determine a valid update code for $package" >&2
    exit 1
fi
code=$((installed + 1))
output="$PWD/build/rollback/Songbook-$tag-debug-$code.apk"
mkdir -p "$(dirname "$output")"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
git archive "$commit" | tar -x -C "$tmp"
(cd "$tmp" && ./gradlew --max-workers=6 :app:assembleDebug "-PsongbookTestVersion=$code" </dev/null)
apk="$tmp/app/build/outputs/apk/debug/app-debug.apk"
identity=$("$tools/aapt" dump badging "$apk" | sed -n '1p')
[[ $identity == "package: name='$package' versionCode='$code' versionName='1.3.0-dev'"* ]] || {
    echo "Unexpected package or version" >&2
    exit 1
}
signers=$("$tools/apksigner" verify --print-certs "$apk")
grep -Fxq "Signer #1 certificate SHA-256 digest: $certificate" <<<"$signers" || {
    echo "Wrong debug signing key, refusing to export APK" >&2
    exit 1
}
cp "$apk" "$output"
echo "$tag ($commit), installed $installed, rollback $code"
sha256sum "$output"
