#!/usr/bin/env bash
# Build Ensakhha.apk without Gradle, using Android build-tools
# directly (aapt2 + javac + d8 + zipalign + apksigner).
# Requirements: JDK 17, Android SDK platforms;android-34 +
# build-tools;34.0.0, curl + python3 (first build only, to fetch
# the pinned binary libraries via fetch-deps.sh).
# Signing: on first build a builder key (ensakhha-release.p12 +
# signing.properties) is generated in this folder. Keep both private and
# backed up: future versions must be signed with the same key to install
# over this one. Builds from this source are not signed with the
# developer's official key and cannot update an official install.
set -euo pipefail
cd "$(dirname "$0")"
./fetch-deps.sh

if [ -z "${ANDROID_HOME:-}" ]; then
  for cand in "$HOME/Android/Sdk" "$HOME/workspace/android-toolchain/sdk" /opt/android-sdk; do
    if [ -d "$cand" ]; then ANDROID_HOME="$cand"; break; fi
  done
fi
if [ -x "$HOME/workspace/android-toolchain/jdk/bin/java" ]; then
  export JAVA_HOME="$HOME/workspace/android-toolchain/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="${1:-./Ensakhha.apk}"
VERSION_CODE="${VERSION_CODE:-4}"
VERSION_NAME="${VERSION_NAME:-1.3}"

rm -rf build/classes build/gen build/dex build/aar build/jars build/assets build/res-zips
mkdir -p build/classes build/gen build/dex build/aar build/jars build/assets build/res-zips "$(dirname "$OUT")"

echo "==> Extracting AAR libraries (Tesseract + ML Kit translate + deps)"
python3 - <<'PY'
import zipfile, glob, os, re, shutil
aars = ['libs/tesseract4android-4.9.0.aar'] + sorted(glob.glob('libs/mlkit/*.aar'))
packages = []
for aar in aars:
    name = os.path.splitext(os.path.basename(aar))[0]
    dest = os.path.join('build/aar', name)
    os.makedirs(dest, exist_ok=True)
    with zipfile.ZipFile(aar) as z:
        z.extractall(dest)
    manifest = os.path.join(dest, 'AndroidManifest.xml')
    if os.path.exists(manifest):
        m = re.search(r'package="([^"]+)"', open(manifest, encoding='utf-8', errors='ignore').read())
        if m and m.group(1) != 'com.defha.ensakhha':
            packages.append(m.group(1))
    # Merge library assets (if any) under build/assets
    lib_assets = os.path.join(dest, 'assets')
    if os.path.isdir(lib_assets):
        for root, dirs, files in os.walk(lib_assets):
            for f in files:
                src = os.path.join(root, f)
                rel = os.path.relpath(src, lib_assets)
                dst = os.path.join('build/assets', rel)
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                shutil.copy(src, dst)
# Our assets win / are added last
for root, dirs, files in os.walk('assets'):
    for f in files:
        src = os.path.join(root, f)
        rel = os.path.relpath(src, 'assets')
        dst = os.path.join('build/assets', rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy(src, dst)
open('build/extra-packages.txt', 'w').write(':'.join(sorted(set(packages))))
print('library packages:', len(set(packages)))
PY

echo "==> Compiling resources (app + libraries)"
"$BT/aapt2" compile --dir res -o build/res-zips/app.zip
for d in build/aar/*/res; do
  if [ -d "$d" ] && [ -n "$(find "$d" -type f | head -1)" ]; then
    name=$(basename "$(dirname "$d")")
    "$BT/aapt2" compile --dir "$d" -o "build/res-zips/$name.zip"
  fi
done

echo "==> Linking APK"
EXTRA_PACKAGES=$(cat build/extra-packages.txt)
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --extra-packages "$EXTRA_PACKAGES" \
  --auto-add-overlay \
  -A build/assets \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  build/res-zips/*.zip

echo "==> Preparing library jars (dropping stale library R classes)"
python3 - <<'PY'
import zipfile, glob, os, re
jars = sorted(glob.glob('build/aar/*/classes.jar')) + sorted(glob.glob('libs/mlkit/*.jar'))
for jar in jars:
    if 'build/aar/' in jar:
        name = jar.split('/')[2] + '.jar'
    else:
        name = os.path.basename(jar)
    dest = os.path.join('build/jars', name)
    with zipfile.ZipFile(jar) as zin, zipfile.ZipFile(dest, 'w', zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            if re.search(r'(^|/)R(\$[^/]*)?\.class$', item.filename):
                continue
            if item.filename.startswith('META-INF/') and item.filename.endswith(('.SF', '.DSA', '.RSA')):
                continue
            zout.writestr(item, zin.read(item.filename))
    print('jar', dest)
PY
CLASSPATH="$ANDROID_JAR:$(ls build/jars/*.jar | tr '\n' ':' | sed 's/:$//')"

echo "==> Compiling Java"
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 \
  -classpath "$CLASSPATH" \
  -d build/classes @build/sources.txt

echo "==> Dexing (app + libraries)"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class') \
  build/jars/*.jar

echo "==> Adding dex + native libraries (arm64-v8a, armeabi-v7a)"
python3 - <<'PY'
import zipfile, shutil, glob, os
shutil.copy('build/unsigned.apk', 'build/with-dex.apk')
with zipfile.ZipFile('build/with-dex.apk', 'a') as z:
    for dex in sorted(glob.glob('build/dex/classes*.dex')):
        z.write(dex, os.path.basename(dex), zipfile.ZIP_DEFLATED)
    seen = set()
    for abi in ('arm64-v8a', 'armeabi-v7a'):
        for so in sorted(glob.glob('build/aar/*/jni/%s/*.so' % abi)):
            arc = 'lib/%s/%s' % (abi, os.path.basename(so))
            if arc in seen:
                continue
            seen.add(arc)
            z.write(so, arc, zipfile.ZIP_DEFLATED)
            print('native', arc, os.path.getsize(so))
PY

echo "==> Aligning"
"$BT/zipalign" -f -p 4 build/with-dex.apk build/aligned.apk

if [ ! -f signing.properties ]; then
  echo "==> Generating signing password (signing.properties, keep private)"
  python3 - <<'PY'
import secrets
with open('signing.properties', 'w') as f:
    f.write('storepass=' + secrets.token_urlsafe(24) + '\n')
    f.write('alias=ensakhha\n')
PY
  chmod 600 signing.properties
fi
STOREPASS=$(grep '^storepass=' signing.properties | cut -d= -f2-)
ALIAS=$(grep '^alias=' signing.properties | cut -d= -f2-)

if [ ! -f ensakhha-release.p12 ]; then
  echo "==> Generating release keystore"
  keytool -genkeypair -keystore ensakhha-release.p12 -storetype PKCS12 \
    -storepass "$STOREPASS" -keypass "$STOREPASS" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Ensakhha,O=Dev Mishari,C=YE"
  chmod 600 ensakhha-release.p12
fi

echo "==> Signing"
"$BT/apksigner" sign --ks ensakhha-release.p12 \
  --ks-pass "pass:$STOREPASS" --key-pass "pass:$STOREPASS" \
  --ks-key-alias "$ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT" build/aligned.apk

"$BT/apksigner" verify --verbose "$OUT"
echo "APK ready: $OUT"
ls -lh "$OUT"
