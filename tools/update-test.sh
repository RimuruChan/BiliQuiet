#!/usr/bin/env bash
# Build two debug APKs in a temporary checkout. The older one serves its own test update
# from assets, so testing installation doesn't require publishing a version on GitHub.
set -euo pipefail
cd "$(dirname "$0")/.."
out="$PWD/update-test-only.apk"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive HEAD | tar -x -C "$tmp"
cd "$tmp"

src=app/src/main/java/dev/biliquiet/module
assets=app/src/main/assets
apk=app/build/outputs/apk/debug/app-debug.apk
mkdir -p "$assets"
sed -i 's/applicationId = "dev.biliquiet.module"/applicationId = "dev.biliquiet.updatetest"/' app/build.gradle.kts
sed -i 's/dev.biliquiet.module.counts/dev.biliquiet.updatetest.counts/' app/src/main/AndroidManifest.xml
sed -i 's/>留白</>留白更新测试</' app/src/main/res/values/strings.xml
rm -r app/src/main/resources/META-INF/xposed
./gradlew :app:assembleDebug
"$ANDROID_HOME/build-tools/37.0.0/aapt" dump badging "$apk" > "$tmp/info"
grep -q "^package: name='dev[.]biliquiet[.]updatetest' " "$tmp/info"
version=$(sed -n "1s/.* versionName='\([^']*\)'.*/\1/p" "$tmp/info")
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
cp "$apk" "$assets/fixture.apk"
sha=$(sha256sum "$apk" | cut -d' ' -f1)
size=$(stat -c %s "$apk")
cat > "$assets/fixture.json" <<JSON
{"draft":false,"prerelease":false,"tag_name":"v$version","body":"仅用于模拟器安装测试。","assets":[{
  "name":"BiliQuiet-$version.apk","state":"uploaded","size":$size,"digest":"sha256:$sha",
  "browser_download_url":"https://github.com/RimuruChan/BiliQuiet/releases/download/v$version/BiliQuiet-$version.apk"
}]}
JSON
# Substitute only the network transport in the older test APK. Keep parsing, download
# verification, lifecycle, package checks and Android's installer intact.
sed -i -E 's/versionCode = [0-9]+/versionCode = 1/; s/versionName = ".*"/versionName = "0.0.1"/' app/build.gradle.kts
sed -i 's/UpdateClient\.latest(/UpdateClient.latest(context, /; s/UpdateClient\.download(/UpdateClient.download(context, /' "$src/AppUpdates.java"
python3 - "$src/UpdateClient.java" <<'PY'
from pathlib import Path
import sys
f = Path(sys.argv[1])
s = f.read_text().replace('latest(String current)', 'latest(android.content.Context context, String current)')
s = s.replace('void download(', 'void download(android.content.Context context, ')
s = s.replace('fetch(', 'fetch(context, ')
s = s[:s.index('    private static void fetch(')] + '''    private static void fetch(android.content.Context context,
            UpdateRelease release, Reader reader) throws IOException {
        try (InputStream in = context.getAssets().open(release == null ? "fixture.json" : "fixture.apk")) {
            reader.read(in);
        }
    }
}
'''
f.write_text(s)
PY
./gradlew :app:assembleDebug
unzip -p "$apk" assets/fixture.apk | sha256sum | grep -F "$sha"
cp "$apk" "$out"
