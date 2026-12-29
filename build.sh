#!/usr/bin/env bash
# Builds AA Notification Pop-Ups without Gradle: aapt2, javac, d8, zipalign, apksigner
# (Android build-tools 37), against the Android 17 platform and AndroidX Core.
#
# Needs:
#   /opt/asdk/bt/              build-tools (aapt2, d8, zipalign, apksigner)
#   /opt/asdk/android-37.jar   Android 17 platform jar
#   SIGN_KS, SIGN_PASS, SIGN_ALIAS environment variables (the release keystore is not in this zip)
# Libraries are downloaded into libs/ from Google's Maven and Maven Central on first build.
set -euo pipefail
cd "$(dirname "$0")"

BT=/opt/asdk/bt
API_JAR=/opt/asdk/android-37.jar
OUT=build
CORE=androidx.core:core:1.13.1

if [ ! -d libs ] || [ -z "$(ls libs 2>/dev/null)" ]; then
  echo "== downloading libraries"
  python3 tools/resolve.py libs "$CORE"
  # Since Kotlin 1.8 the jdk7/jdk8 extras live inside kotlin-stdlib itself; older copies clash with it.
  rm -f libs/org.jetbrains.kotlin__kotlin-stdlib-jdk7-* libs/org.jetbrains.kotlin__kotlin-stdlib-jdk8-*
fi

rm -rf "$OUT"; mkdir -p "$OUT"/{gen,classes,flat,aar,dex}

echo "== unpacking libraries"
CP="$API_JAR"
LIB_JARS=()
EXTRA_PKGS=()
OVERLAYS=()
for f in libs/*; do
  n=$(basename "$f"); n=${n%.*}
  case "$f" in
    *.jar) LIB_JARS+=("$f") ;;
    *.aar)
      d="$OUT/aar/$n"; mkdir -p "$d"; (cd "$d" && unzip -q -o "../../../$f")
      [ -f "$d/classes.jar" ] && LIB_JARS+=("$d/classes.jar")
      for j in "$d"/libs/*.jar; do [ -f "$j" ] && LIB_JARS+=("$j"); done
      pkg=$(grep -o 'package="[^"]*' "$d/AndroidManifest.xml" | cut -d'"' -f2)
      if [ -d "$d/res" ] && [ -n "$(ls "$d/res")" ]; then
        "$BT/aapt2" compile --dir "$d/res" -o "$OUT/flat/$n.zip"
        OVERLAYS+=(-R "$OUT/flat/$n.zip")
        EXTRA_PKGS+=("$pkg")
      fi ;;
  esac
done
for j in "${LIB_JARS[@]}"; do CP="$CP:$j"; done

echo "== resources"
"$BT/aapt2" compile --dir res -o "$OUT/flat/app.zip"
EXTRA=$(IFS=:; echo "${EXTRA_PKGS[*]}")
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$API_JAR" --manifest AndroidManifest.xml \
    --java "$OUT/gen" --extra-packages "$EXTRA" --auto-add-overlay \
    --min-sdk-version 34 --target-sdk-version 37 \
    "$OUT/flat/app.zip" "${OVERLAYS[@]}"

echo "== javac"
javac -nowarn -Xlint:-options --release 11 -encoding UTF-8 \
      -cp "$CP" -d "$OUT/classes" \
      $(find src "$OUT/gen" -name '*.java') 2>&1 | grep -v -e '^Picked up' -e '^warning: \[options\]' || true
[ -n "$(find "$OUT/classes" -name 'Forwarder.class')" ] || { echo "compile failed"; exit 1; }

echo "== dex"
( cd "$OUT/classes" && zip -q -r ../app-classes.jar . )
"$BT/d8" --release --min-api 34 --lib "$API_JAR" --output "$OUT/dex" \
    "$OUT/app-classes.jar" "${LIB_JARS[@]}" 2>&1 | grep -v -e '^Picked up' -e 'Warning in' -e 'Type `' -e '^$' || true
[ -f "$OUT/dex/classes.dex" ] || { echo "dex failed"; exit 1; }

echo "== package"
( cd "$OUT/dex" && zip -q -j ../unsigned.apk classes*.dex )
# Kotlin and library metadata some code reads at runtime.
for j in "${LIB_JARS[@]}"; do
  ( mkdir -p "$OUT/meta" && cd "$OUT/meta" && unzip -q -o "../../$j" 'META-INF/*.kotlin_module' 'META-INF/*.version' 2>/dev/null || true )
done
[ -d "$OUT/meta/META-INF" ] && ( cd "$OUT/meta" && zip -q -r ../unsigned.apk META-INF )
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "== sign"
: "${SIGN_KS:?set SIGN_KS to the release keystore}" "${SIGN_PASS:?}" "${SIGN_ALIAS:?}"
VERSION=$(grep -o 'versionName="[^"]*' AndroidManifest.xml | cut -d'"' -f2)
APK="$OUT/AANotificationPopUps-$VERSION.apk"
"$BT/apksigner" sign --ks "$SIGN_KS" --ks-pass "pass:$SIGN_PASS" --key-pass "pass:$SIGN_PASS" \
    --ks-key-alias "$SIGN_ALIAS" --min-sdk-version 34 --out "$APK" "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose "$APK" 2>&1 | grep -v '^Picked up' | head -6
ls -la "$APK"
