#!/usr/bin/env bash
# Run against the original 64-bit CN client in a disposable AVD. No app is installed.
set -euo pipefail
if [ "$#" != 2 ] || [[ "$1" != emulator-* ]]; then
  echo "Usage: $0 emulator-5554 /absolute/path/to/client.apk" >&2
  exit 2
fi
serial="$1"; apk="$2"
echo "640808d91a9b8c51efe9056a984cddba3a67a99e2509dce52eb6b91dc0c1d09d  $apk" | sha256sum --check
cd "$(dirname "$0")/.."
: "$ANDROID_HOME"
sdk="$ANDROID_HOME/platforms/android-37/android.jar"
[ -f "$sdk" ] || sdk="$ANDROID_HOME/platforms/android-37.0/android.jar"
bt="$ANDROID_HOME/build-tools/37.0.0"
export PATH="$ANDROID_HOME/platform-tools:$bt:$PATH"
out=$(mktemp -d)
remote="/data/local/tmp/bq-test-$$"
cleanup() {
  rm -rf "$out"
  adb -s "$serial" shell -n rm -f "$remote/test.jar" "$remote/input.apk" || true
  adb -s "$serial" shell -n rmdir "$remote" || true
}
trap cleanup EXIT
curl -fLsS https://repo.maven.apache.org/maven2/io/github/libxposed/api/102.0.0/api-102.0.0.aar -o "$out/api.aar"
echo "423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0  $out/api.aar" | sha256sum --check
unzip -p "$out/api.aar" classes.jar >"$out/api.jar"
mkdir -p "$out/obj"
javac --release 17 -encoding UTF-8 -cp "$sdk:$out/api.jar" -d "$out/obj" \
  app/src/main/java/dev/biliquiet/module/{Hooks,Reporter,Routes,Once,Rules,Targets,DexIndex}.java tests/ArtSmoke.java
jar cf "$out/code.jar" -C "$out/obj" .
d8 --min-api 28 --lib "$sdk" --output "$out/payload.zip" "$out/code.jar" "$out/api.jar"
adb -s "$serial" shell -n mkdir "$remote"
adb -s "$serial" push "$out/payload.zip" "$remote/test.jar"
adb -s "$serial" push "$apk" "$remote/input.apk"
adb -s "$serial" shell -n chmod 0444 "$remote/test.jar" "$remote/input.apk"
adb -s "$serial" shell -n "CLASSPATH=$remote/test.jar app_process /system/bin dev.biliquiet.module.ArtSmoke $remote/input.apk"
