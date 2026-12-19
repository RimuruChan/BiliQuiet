#!/usr/bin/env bash
# Generate two small clients with different symbol names. They contain no application code.
set -euo pipefail
cd "$(dirname "$0")/.."
bt="${ANDROID_HOME:?}/build-tools/37.0.0"
sdk="$ANDROID_HOME/platforms/android-37/android.jar"
[ -f "$sdk" ] || sdk="$ANDROID_HOME/platforms/android-37.0/android.jar"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir "$out/check"
javac --release 17 -d "$out/check" app/src/main/java/dev/biliquiet/module/{DexIndex,Targets}.java tests/DiscoveryTest.java
for tag in Blue Green; do
  root="$out/$tag"
  mkdir -p "$root/src" "$root/classes"
  cd "$root/src"
  cat > SuspendLambda.java <<'JAVA'
package kotlin.coroutines.jvm.internal;
public abstract class SuspendLambda { public abstract Object invokeSuspend(Object value); }
JAVA
  if [[ "$tag" == Blue ]]; then suffix=6; else suffix=15; fi
  for player in theseus theseus2; do
    cat > "$player.java" <<'JAVA'
package com.bilibili.ship.PLAYER.united.player.mediaplay.network;
import kotlin.coroutines.jvm.internal.SuspendLambda;
class NetworkShowToastService$showFreeDataGuideToast$NUMBER extends SuspendLambda {
    public Object invokeSuspend(Object value) { return value; }
}
class NetworkShowToastService$showFreeDataGuideToast$NUMBER$1 extends SuspendLambda {
    public Object invokeSuspend(Object value) { return value; }
}
class NetworkShowToastService$showFreeDataGuideToast$3 {
    public Object invokeSuspend(Object value) { return value; }
}
class NetworkShowToastService$showCellularToast$1 extends SuspendLambda {
    public Object invokeSuspend(Object value) { return value; }
}
class NetworkShowToastService$showFreeDataToast$1 extends SuspendLambda {
    public Object invokeSuspend(Object value) { return value; }
}
JAVA
    sed -i "s/PLAYER/$player/g; s/NUMBER/$suffix/g" "$player.java"
  done
  cat > IAdUnderPlayer.java <<'JAVA'
package com.bilibili.gripper.api.ad.biz.videodetail.underplayer;
public interface IAdUnderPlayer {}
JAVA
  cat > IAdPausedPageRequestResult.java <<'JAVA'
package kntr.app.ad.base.protocol.biz.vd.pausedpage;
public interface IAdPausedPageRequestResult {}
JAVA
  cat > Ads.java <<JAVA
package kntr.app.ad.biz.videodetail.pausedpage;
class ${tag}Result implements kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult {}
class AdPausedPageData {}
class ${tag}Decoder {
    public static AdPausedPageData renamed${tag}(byte[] input) {return null;}
}
class Decoy { public static Object renamed(byte[] data) {return null;} }
JAVA
  cat > Banner.java <<JAVA
package synthetic;
import com.bilibili.gripper.api.ad.biz.videodetail.underplayer.IAdUnderPlayer;
class ${tag}Banner implements IAdUnderPlayer {}
abstract class AbstractBanner implements IAdUnderPlayer {}
class Unrelated { public Object getUpperAdView() {return null;} }
class ErrorResult implements kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult {}
JAVA
  cat > Uri.java <<'JAVA'
package com.bilibili.lib.brouter.uri;
public class Uri {}
JAVA
  cat > Requests.java <<JAVA
package com.bilibili.lib.brouter.api.internal;
import com.bilibili.lib.brouter.uri.Uri;
class AbstractRouteRequest {
    abstract static class ${tag}Base { ${tag}Base route${tag}(Uri uri){return this;} }
}
class DefaultRouteRequest {
    static class ${tag}Child extends AbstractRouteRequest.${tag}Base {
        ${tag}Child merge${tag}(Uri uri){return this;}
    }
}
JAVA
  cat > Search.java <<JAVA
package com.bapis.bilibili.polymer.app.search.v1;
class ${tag}Item {
    interface Kind {}
    public Kind getCardItem() {return null;}
    static class Promotion implements Kind { public ${tag}Data getValue() {return null;} }
    static class Other implements Kind { public Other getValue() {return null;} }
}
class ${tag}Data {
    public String getJsonStr(){return null;}
    public String toString(){return "KSearchAdCard(jsonStr=";}
}
class OtherData {public String getJsonStr(){return "normal";}}
JAVA
  cat > Mode.java <<JAVA
package com.bilibili.pegasus;
enum PegasusVideoMode { MODE_USER_AUTO }
class ${tag}Mode {public PegasusVideoMode getVideoMode() {return null;}}
JAVA
  cat > KntrMode.java <<JAVA
package kntr.common.listcommon.pegasus;
enum PegasusVideoMode { MODE_USER_AUTO }
class ${tag}Provider {public PegasusVideoMode invoke() {return null;}}
JAVA
  cat > BiliApiDataCallback.java <<'JAVA'
package com.bilibili.okretro;
public abstract class BiliApiDataCallback {public abstract void onDataSuccess(Object obj);}
JAVA
  cat > Feeds.java <<JAVA
package com.bilibili.pegasus.api.modelv2;
import com.bilibili.okretro.BiliApiDataCallback;
class PegasusFeedResponse {}
class PegasusHotFeedResponse {}
class ${tag}Home extends BiliApiDataCallback {
    public Object result;
    public void onDataSuccess(Object data){result=(PegasusFeedResponse)data;}
}
class ${tag}Popular extends BiliApiDataCallback {
    public Object result;
    public void onDataSuccess(Object data){result=(PegasusHotFeedResponse)data;}
}
JAVA
  javac --release 17 -d "$root/classes" ./*.java
  jar cf "$root/models.jar" -C "$root/classes" .
  "$bt/d8" --min-api 28 --lib "$sdk" --output "$root/client.zip" "$root/models.jar"
done
java -cp "$out/check" dev.biliquiet.module.DiscoveryTest "$out"
