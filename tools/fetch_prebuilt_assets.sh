#!/usr/bin/env bash
# Put the two prebuilt asset sets the APK carries into app/src/main/assets/, checked byte for byte:
#
#   assets/ditlibs/libggml-htp-v69..v85.so   the DiT engine's Hexagon DSP skels (ggml, MIT). The engine itself
#                                            (libdit_engine.so) is downloaded by the app at run time and the skels
#                                            must match it, so they come from the engine's own release, under the
#                                            archive name DitEngine.SKELS_ZIP names (`ditlibs-185.zip` on 1.6.430,
#                                            `ditlibs-211.zip` on 1.6.413, `ditlibs-no223.zip` on 1.6.414), and their sha256 from DitEngine.SKELS.
#                                            The build checks them again (buildSrc/StagedLibs).
#   assets/npu/canary_*                      the 58 KB NPU canary that gates the video route on v79, out of a
#                                            published release APK.
#
#   bash tools/fetch_prebuilt_assets.sh
#
# Rebuilding them instead: the skels come out of .github/workflows/dit-engine.yml (Hexagon SDK in a
# container) with the patch series in backend-patches/dit/series; see docs/BUILDING.md. Both are optional:
# without the skels the DiT models cannot run on the NPU, without the canary the NPU video route
# stays off; everything else works.
set -euo pipefail

HERE="$(cd "$(dirname "$0")/.." && pwd)"
TAG=v1.6.358
APK_URL="https://github.com/AbrahamPaulJ/nightmare-mobile/releases/download/$TAG/nightmare-1.6.358.apk"
APK_SHA=6e8d8ea8931db06ca94048548cb20901e92ec6722e1d58e94d4f66f366ed58bb

# sha256 and path inside the APK
FILES="
efd3a47179d8d477ffeb8776c5b491bd97d07aaf49957d0278334a323ee3fe0a assets/npu/canary_in.raw
7aaa9490f0b57b72316de594968d3f3db88a9b5e2d057e3627b94e992503e284 assets/npu/canary_ref.raw
fdcdec00c2d16909eca2090eeab79fcf32ddb5c7045d9ef79f4924a6f5fc3a8d assets/npu/canary_v79.bin
"

for t in curl sha256sum python3; do command -v "$t" >/dev/null || { echo "!! $t is not on PATH" >&2; exit 1; }; done
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# ⚠ `unzip` is not on every machine this runs on (the phone's build box has python3 and no unzip),
# so the archives are unpacked with python's zipfile.
unzip_to() {  # unzip_to ARCHIVE DEST
    python3 - "$1" "$2" <<'PY'
import sys, zipfile, os
archive, dest = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(archive) as z:
    z.extractall(dest)
PY
}

put() {  # put SHA FILE PATH-UNDER-app/src/main
    echo "$1  $2" | sha256sum -c --quiet - || { echo "!! $3 does not match" >&2; exit 1; }
    mkdir -p "$HERE/app/src/main/$(dirname "$3")"
    cp "$2" "$HERE/app/src/main/$3"
    # A fresh mtime, or Gradle's asset merge can keep an older copy of the same size.
    touch "$HERE/app/src/main/$3"
    echo "ok      app/src/main/$3"
}

ENGINE_KT="$HERE/app/src/main/java/com/abrah/nightmare/DitEngine.kt"
SKELS_ZIP="$(sed -n 's/^ *internal const val SKELS_ZIP = "\([^"]*\)".*/\1/p' "$ENGINE_KT")"
[ -n "$SKELS_ZIP" ] || { echo "!! no SKELS_ZIP in DitEngine.kt" >&2; exit 1; }
SKELS_URL="$(grep -A1 'const val NPU_URL' "$ENGINE_KT" | grep -o 'https://[^"]*' | sed "s#/[^/]*\$#/$SKELS_ZIP#")"
echo "downloading $SKELS_URL"
curl -fL --retry 3 -o "$TMP/ditlibs.zip" "$SKELS_URL"
unzip_to "$TMP/ditlibs.zip" "$TMP/skels"
PINS="$(sed -n 's/^ *"\(libggml-htp-v[0-9]*\.so\)" to "\([0-9a-f]\{64\}\)".*/\2 \1/p' "$ENGINE_KT")"
[ -n "$PINS" ] || { echo "!! no skels pinned in DitEngine.kt" >&2; exit 1; }
while read -r sum name; do put "$sum" "$TMP/skels/$name" "assets/ditlibs/$name"; done <<< "$PINS"

echo "downloading $APK_URL"
curl -fL --retry 3 -o "$TMP/app.apk" "$APK_URL"
echo "$APK_SHA  $TMP/app.apk" | sha256sum -c --quiet - || { echo "!! the release APK changed" >&2; exit 1; }

while read -r sum path; do
    [ -n "$path" ] || continue
    mkdir -p "$TMP/x"
    python3 - "$TMP/app.apk" "$path" "$TMP/x" <<'PY'
import sys, zipfile, os
archive, member, dest = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(archive) as z:
    z.extract(member, dest)
PY
    put "$sum" "$TMP/x/$path" "$path"
done <<< "$FILES"
