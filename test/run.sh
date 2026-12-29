#!/usr/bin/env bash
# Runs the Robolectric tests of the forwarding logic (which notifications go to the car, with
# what words, buttons and channel). Build the app with ../build.sh first.
# Test libraries are downloaded into test/tlibs on the first run; Robolectric downloads its
# Android 16 runtime on first use. How Android Auto draws the messages can only be checked in a car.
set -euo pipefail
cd "$(dirname "$0")"
APP=..
if [ ! -d tlibs ] || [ -z "$(ls tlibs 2>/dev/null)" ]; then
  python3 ../tools/resolve.py tlibs org.robolectric:robolectric:4.18.1 junit:junit:4.13.2
  rm -f tlibs/*nativeruntime-dist-compat*   # large native graphics runtime, not needed here
  # Two runtime libraries the resolver misses.
  curl -sSf --retry 3 -o tlibs/org.hamcrest__hamcrest-core-1.3.jar https://repo1.maven.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar
  curl -sSf --retry 3 -o tlibs/org.bouncycastle__bcprov-jdk18on-1.86.jar https://repo1.maven.org/maven2/org/bouncycastle/bcprov-jdk18on/1.86/bcprov-jdk18on-1.86.jar
fi
rm -rf work && mkdir -p work/aar work/classes
CP="$APP/build/classes"
for f in "$APP"/build/aar/*/classes.jar; do CP="$CP:$f"; done
for f in "$APP"/libs/*.jar tlibs/*.jar; do CP="$CP:$f"; done
for f in tlibs/*.aar; do n=$(basename "$f" .aar); mkdir -p "work/aar/$n"; unzip -q -o "$f" -d "work/aar/$n"; [ -f "work/aar/$n/classes.jar" ] && CP="$CP:work/aar/$n/classes.jar"; done
javac -nowarn --release 17 -encoding UTF-8 -cp "/opt/asdk/android-37.jar:$CP" -d work/classes $(find src -name '*.java') 2>&1 | grep -v -e 'Picked up' -e '^Note:' || true
[ -f work/classes/com/aanotificationpopups/app/ForwarderTest.class ] || { echo "test compile failed"; exit 1; }
# The Android stubs go last, as Gradle puts them: Robolectric replaces them with its own Android.
java -cp "work/classes:$CP:/opt/asdk/android-37.jar" org.junit.runner.JUnitCore com.aanotificationpopups.app.ForwarderTest 2>&1 \
  | grep -v -e 'Picked up' -e 'Matching wrappers'
