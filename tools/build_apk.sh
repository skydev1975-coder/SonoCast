#!/bin/bash
# Builds SonoCast.apk using Ubuntu's Android build tools.
# App code is compiled against the REAL Android API 23 library.
# Only a few newer calls live in Compat.java, compiled against tiny hand-written stubs.
set -e
P="$(cd "$(dirname "$0")/.." && pwd)"
B="$P/../apkbuild"
FW=/usr/share/android-framework-res/framework-res.apk
J=/usr/lib/android-sdk/platforms/android-23/android.jar
SRC=$P/app/src/main/java
VNAME=${VNAME:-1.1.0}; VCODE=${VCODE:-4}
rm -rf $B && mkdir -p $B/{compiled,gen,classes,dex,stubcls}
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.sky75.sonocast">|' $P/app/src/main/AndroidManifest.xml > $B/AndroidManifest.xml
aapt2 compile --dir $P/app/src/main/res -o $B/compiled/
aapt2 link -o $B/base.apk -I $FW --manifest $B/AndroidManifest.xml --java $B/gen \
  --min-sdk-version 29 --target-sdk-version 34 --version-code $VCODE --version-name $VNAME \
  --auto-add-overlay $B/compiled/*.flat
find $P/tools/stubs2/src -name '*.java' > $B/stubs.txt
javac --release 8 -nowarn -cp $J -d $B/stubcls @$B/stubs.txt 2>&1 | grep -v -e Picked -e Note || true
# 1) Compat: stubs first so the newer calls resolve
javac --release 8 -nowarn -cp $B/stubcls:$J -d $B/classes $SRC/com/sky75/sonocast/Compat.java 2>&1 | grep -v -e Picked -e Note || true
# 2) everything else: REAL android.jar first (stubs only fill in brand-new classes)
find $SRC $B/gen -name '*.java' ! -name Compat.java > $B/src.txt
javac --release 8 -nowarn -cp $B/classes:$J:$B/stubcls -d $B/classes @$B/src.txt 2>&1 | grep -v -e Picked -e Note || true
test -f $B/classes/com/sky75/sonocast/MainActivity.class || { echo "COMPILE FAILED"; exit 1; }
dalvik-exchange --dex --min-sdk-version=29 --output=$B/dex/classes.dex $B/classes 2>&1 | grep -v -e Picked -e _JAVA || true
cp $B/base.apk $B/unsigned.apk
(cd $B/dex && zip -q -j $B/unsigned.apk classes.dex)
zipalign -f -p 4 $B/unsigned.apk $B/aligned.apk
apksigner sign --ks $P/app/sonocast.jks --ks-pass pass:sonocast --key-pass pass:sonocast --ks-key-alias sonocast \
  --v1-signing-enabled true --v2-signing-enabled true --out $B/SonoCast.apk $B/aligned.apk 2>&1 | grep -v Picked || true
apksigner verify $B/SonoCast.apk 2>&1 | grep -v Picked | head -2 || true
