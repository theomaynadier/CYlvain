#!/usr/bin/env bash
# APK de CYlvain (pas de Gradle : aapt2 + javac + d8 + zipalign + apksigner).
#   ./build.sh   ->  build/chrono-cydera.apk (signé avec une clé dans signing/dev.keystore, créée seulement si absente)
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
bt="$SDK/build-tools/35.0.0"
platform="$SDK/platforms/android-35/android.jar"
for f in "$bt/aapt2" "$bt/zipalign" "$bt/lib/apksigner.jar" "$platform"; do
  [ -f "$f" ] || { echo "SDK Android incomplet : $f manquant" >&2; exit 1; }
done
dexjar="$bt/lib/d8.jar"; [ -f "$dexjar" ] || dexjar="$bt/lib/r8.jar"
JAVA="$(command -v java)"

rm -rf build/gen build/classes build/dex build/resources.zip build/*.apk
mkdir -p build/classes build/dex build/gen

# Clé HORS de build/ (jamais regénérée : une autre clé empêcherait les mises à jour sur le téléphone).
keystore=signing/dev.keystore; keypass=signing/dev-password.txt
if [ ! -s "$keystore" ]; then
  mkdir -p signing
  head -c 24 /dev/urandom | base64 > "$keypass"
  "$JAVA" --module java.base/sun.security.tools.keytool.Main -genkeypair -alias chrono \
    -keyalg RSA -keysize 3072 -validity 3650 -storetype PKCS12 -keystore "$keystore" \
    -storepass:file "$keypass" -dname 'CN=CYlvain debug' > /dev/null 2>&1
  echo 'Clé créée dans signing/ : à conserver et sauvegarder, ne jamais la regénérer.'
fi

"$bt/aapt2" compile --dir res -o build/resources.zip
# DEBUG=1 : version de test pour l'émulateur seulement (débogable, HTTP autorisé vers le serveur de test local).
manifest=AndroidManifest.xml
if [ -n "${DEBUG:-}" ]; then
  manifest=build/AndroidManifest.debug.xml
  sed 's|<application|<application android:usesCleartextTraffic="true"|' AndroidManifest.xml > "$manifest"
fi
"$bt/aapt2" link -o build/resources.apk -I "$platform" --manifest "$manifest" \
  --auto-add-overlay --java build/gen build/resources.zip ${DEBUG:+--debug-mode}

find src build/gen -name '*.java' > build/sources.txt
"$JAVA" --module jdk.compiler/com.sun.tools.javac.Main --release 11 -encoding UTF-8 -nowarn \
  -classpath "$platform" -d build/classes @build/sources.txt
(cd build/classes && rm -f ../classes.jar && zip -qr ../classes.jar .)

"$JAVA" -cp "$dexjar" com.android.tools.r8.D8 --min-api 26 --lib "$platform" \
  --output build/dex build/classes.jar

# classes.dex est ajouté à l'APK de ressources
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)

"$bt/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$JAVA" -jar "$bt/lib/apksigner.jar" sign --ks "$keystore" --ks-key-alias chrono \
  --ks-pass "file:$keypass" --v4-signing-enabled false --out build/chrono-cydera.apk build/aligned.apk
"$JAVA" -jar "$bt/lib/apksigner.jar" verify build/chrono-cydera.apk
echo "APK : $PWD/build/chrono-cydera.apk ($(stat -c %s build/chrono-cydera.apk) octets)"
