#!/usr/bin/env bash
# Instala e configura a aplicação Porta 5555 numa box Android TV / Google TV via ADB.
#
#   bash tools/configurar-box.sh 192.0.2.10
set -euo pipefail
cd "$(dirname "$0")/.."

if [ $# -lt 1 ] || [ -z "${1:-}" ]; then
  echo "Utilização: bash tools/configurar-box.sh <IP_DA_BOX> [--build]" >&2
  exit 2
fi

IP="$1"
FORCAR_BUILD=false
if [ "${2:-}" = "--build" ]; then
  FORCAR_BUILD=true
fi

command -v adb >/dev/null 2>&1 || { echo "adb não encontrado no PATH." >&2; exit 1; }

APK="Porta5555.apk"
if $FORCAR_BUILD || [ ! -f "$APK" ]; then
  bash ./build.sh
fi

echo "A procurar ligação ADB para $IP..."
adb connect "$IP:5555" >/dev/null 2>&1 || true

SERIAL="$(adb devices | awk -v ip="$IP" '$2 == "device" && index($1, ip ":") == 1 {print $1; exit}')"
if [ -z "$SERIAL" ]; then
  PORTA_MDNS="$(adb mdns services 2>/dev/null | awk -v ip="$IP" '$2 == "_adb-tls-connect._tcp" && index($3, ip ":") == 1 {sub(ip ":", "", $3); print $3; exit}' || true)"
  if [ -n "$PORTA_MDNS" ]; then
    adb connect "$IP:$PORTA_MDNS" >/dev/null 2>&1 || true
    SERIAL="$IP:$PORTA_MDNS"
  fi
fi

if [ -z "$SERIAL" ]; then
  echo "Não foi possível encontrar $IP ligado no adb (verifique 'adb devices')." >&2
  exit 1
fi

echo "Dispositivo selecionado: $SERIAL"
echo "1/4 A instalar $APK..."
adb -s "$SERIAL" install -r "$APK"

echo "2/4 A conceder permissão WRITE_SECURE_SETTINGS e isenções de bateria..."
adb -s "$SERIAL" shell pm grant io.porta5555 android.permission.WRITE_SECURE_SETTINGS
adb -s "$SERIAL" shell dumpsys deviceidle whitelist +io.porta5555 >/dev/null 2>&1 || true
adb -s "$SERIAL" shell cmd appops set io.porta5555 RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
adb -s "$SERIAL" shell cmd appops set io.porta5555 RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true

ADBKEY="$HOME/.android/adbkey"
if [ -f "$ADBKEY" ]; then
  echo "3/4 A importar a chave ADB local para a aplicação..."
  adb -s "$SERIAL" exec-in content write --uri content://io.porta5555.chave/adbkey < "$ADBKEY" || true
  ESTADO_CHAVE=""
  for _ in 1 2 3 4 5 6; do
    ESTADO_CHAVE="$(adb -s "$SERIAL" shell content query --uri content://io.porta5555.chave/adbkey 2>/dev/null || true)"
    case "$ESTADO_CHAVE" in
      *presente=1*origem=importada*) break ;;
    esac
    sleep 0.5
  done
  if ! printf '%s' "$ESTADO_CHAVE" | grep -q 'origem=importada'; then
    adb -s "$SERIAL" shell content write --uri content://io.porta5555.chave/adbkey < "$ADBKEY" || true
    sleep 1
    ESTADO_CHAVE="$(adb -s "$SERIAL" shell content query --uri content://io.porta5555.chave/adbkey 2>/dev/null || true)"
  fi
  echo "Estado da chave na box: $ESTADO_CHAVE"
else
  echo "3/4 Aviso: $ADBKEY não encontrado; a app irá gerar uma chave própria."
fi

echo "4/4 A abrir a aplicação Porta 5555 na box..."
adb -s "$SERIAL" shell am start -n io.porta5555/.MainActivity

echo "Configuração concluída."
