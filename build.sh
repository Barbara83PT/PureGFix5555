#!/usr/bin/env bash
# Compila o APK da aplicação PureG Fix5555 sem Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
set -euo pipefail
cd "$(dirname "$0")"

OUTPUT_APK="PureGFix5555.apk"
if [ "${1:-}" = "--out" ] && [ -n "${2:-}" ]; then
  OUTPUT_APK="$2"
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" /opt/homebrew/share/android-commandlinetools \
           /usr/local/share/android-commandlinetools /usr/lib/android-sdk; do
    if [ -d "$d/build-tools" ]; then SDK="$d"; break; fi
  done
fi
[ -n "$SDK" ] && [ -d "$SDK/build-tools" ] || { echo "Android SDK não encontrado. Defina ANDROID_HOME." >&2; exit 1; }
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
AJ="$(ls -d "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1 || true)"
[ -f "${AJ:-}" ] || { echo "Plataforma Android não encontrada em $SDK/platforms." >&2; exit 1; }

JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
KEYTOOL="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
command -v "$JAVAC" >/dev/null 2>&1 || { echo "JDK não encontrado. Instale o JDK 17+ e defina JAVA_HOME." >&2; exit 1; }

CPSEP=:; BAT=
case "$(uname -s 2>/dev/null)" in MINGW*|MSYS*|CYGWIN*) CPSEP=";"; BAT=.bat ;; esac
d8() {
  if [ -n "$BAT" ]; then "$JAVA" -Xmx1024M -Xss1m -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 "$@"
  else "$BT/d8" "$@"; fi
}
apksigner() {
  if [ -n "$BAT" ]; then "$JAVA" -jar "$BT/lib/apksigner.jar" "$@"
  else "$BT/apksigner" "$@"; fi
}

rm -rf out && mkdir -p out/gen out/classes

"$BT/aapt2" compile --dir app/res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$AJ" --manifest app/AndroidManifest.xml --java out/gen out/res.zip \
  --min-sdk-version 26 --target-sdk-version 33

"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 \
  -bootclasspath "$AJ$CPSEP$BT/core-lambda-stubs.jar" \
  -classpath "$AJ" -encoding UTF-8 -d out/classes $(find app/src out/gen -name '*.java')

d8 --release --min-api 26 --lib "$AJ" --output out $(find out/classes -name '*.class')

if command -v zip >/dev/null 2>&1; then
  (cd out && zip -qj base.apk classes.dex)
else
  "$JAR" -u -M -f out/base.apk -C out classes.dex
fi

"$BT/zipalign" -f -p 4 out/base.apk out/aligned.apk

KEYSTORE="${PURE_G_KEYSTORE:-${PORTA5555_KEYSTORE:-}}"
KS_PASS="${PURE_G_KEYSTORE_PASS:-${PORTA5555_KEYSTORE_PASS:-}}"
KEY_ALIAS="${PURE_G_KEY_ALIAS:-}"

if [ -z "$KEYSTORE" ]; then
  PROPS="${PURE_G_SIGNING_PROPS:-$HOME/.pureg-assinaturas/pureg-fix5555/signing.properties}"
  if [ -f "$PROPS" ]; then
    while IFS='=' read -r k v || [ -n "${k:-}" ]; do
      k="${k#"${k%%[![:space:]]*}"}"
      k="${k%"${k##*[![:space:]]}"}"
      v="${v%$'\r'}"
      v="${v#"${v%%[![:space:]]*}"}"
      v="${v%"${v##*[![:space:]]}"}"
      case "$k" in
        storeFile) KEYSTORE="$v" ;;
        storePassword) KS_PASS="$v" ;;
        keyAlias) KEY_ALIAS="$v" ;;
      esac
    done < "$PROPS"
  fi
fi

if [ -n "$KEYSTORE" ]; then
  [ -f "$KEYSTORE" ] || { echo "Keystore não encontrada: $KEYSTORE" >&2; exit 1; }
  [ -n "$KS_PASS" ] || { echo "Defina PURE_G_KEYSTORE_PASS ou storePassword em signing.properties." >&2; exit 1; }
  export PURE_G_KS_PASS="$KS_PASS"
  if [ -n "$KEY_ALIAS" ]; then
    apksigner sign --ks "$KEYSTORE" --ks-pass env:PURE_G_KS_PASS --key-pass env:PURE_G_KS_PASS \
      --ks-key-alias "$KEY_ALIAS" --out "$OUTPUT_APK" out/aligned.apk
  else
    apksigner sign --ks "$KEYSTORE" --ks-pass env:PURE_G_KS_PASS --key-pass env:PURE_G_KS_PASS \
      --out "$OUTPUT_APK" out/aligned.apk
  fi
  unset PURE_G_KS_PASS KS_PASS
else
  echo "Aviso: assinatura oficial não configurada; a assinar com chave local de teste." >&2
  LOCAL="pureg-fix5555-local.keystore"
  if [ ! -f "$LOCAL" ]; then
    "$KEYTOOL" -genkeypair -keystore "$LOCAL" -alias pureg-fix5555 -keyalg RSA -keysize 2048 -validity 20000 \
      -storepass pureg-fix5555-local -keypass pureg-fix5555-local -dname "CN=PureG Fix5555 (local)"
  fi
  apksigner sign --ks "$LOCAL" --ks-pass pass:pureg-fix5555-local --key-pass pass:pureg-fix5555-local \
    --out "$OUTPUT_APK" out/aligned.apk
fi

echo "Compilado $OUTPUT_APK ($(du -h "$OUTPUT_APK" | cut -f1))."
