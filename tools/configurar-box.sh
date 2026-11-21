#!/usr/bin/env bash
# Instala e configura a aplicação PureG Fix5555 numa box Android TV / Google TV via ADB.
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

APK="PureGFix5555.apk"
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
if [ -z "$SERIAL" ] && command -v python3 >/dev/null 2>&1; then
  PORTA_TLS="$(python3 - "$IP" <<'PY' || true
import socket, struct, sys
from concurrent.futures import ThreadPoolExecutor

ip = sys.argv[1]
abertas = []
def chk(p):
    s = socket.socket()
    s.settimeout(0.3)
    if s.connect_ex((ip, p)) == 0:
        abertas.append(p)
    s.close()

with ThreadPoolExecutor(max_workers=64) as ex:
    ex.map(chk, range(30000, 51000))

pl = b"host::\x00"
pkt = struct.pack("<6I", 0x4e584e43, 0x01000001, 262144, len(pl), sum(pl), 0x4e584e43 ^ 0xffffffff) + pl
for p in sorted(abertas):
    s = socket.socket()
    s.settimeout(1.2)
    try:
        s.connect((ip, p))
        s.sendall(pkt)
        r = s.recv(24)
        if len(r) >= 4 and struct.unpack("<I", r[:4])[0] == 0x534c5453:
            print(p)
            break
    except Exception:
        pass
    finally:
        s.close()
PY
)"
  if [ -n "${PORTA_TLS:-}" ]; then
    adb connect "$IP:$PORTA_TLS" >/dev/null 2>&1 || true
    SERIAL="$IP:$PORTA_TLS"
  fi
fi

if [ -z "$SERIAL" ]; then
  echo "Não foi possível encontrar $IP ligado no adb (verifique 'adb devices')." >&2
  exit 1
fi

echo "Dispositivo selecionado: $SERIAL"
echo "1/4 A instalar $APK na memória interna..."
adb -s "$SERIAL" install -r -f "$APK"

echo "2/4 A conceder permissão WRITE_SECURE_SETTINGS e isenções de bateria..."
adb -s "$SERIAL" shell pm grant io.pureg.fix5555 android.permission.WRITE_SECURE_SETTINGS
adb -s "$SERIAL" shell dumpsys deviceidle whitelist +io.pureg.fix5555 >/dev/null 2>&1 || true
adb -s "$SERIAL" shell cmd appops set io.pureg.fix5555 RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
adb -s "$SERIAL" shell cmd appops set io.pureg.fix5555 RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true

ADBKEY="$HOME/.android/adbkey"
if [ -f "$ADBKEY" ]; then
  echo "3/4 A importar a chave ADB local para a aplicação..."
  adb -s "$SERIAL" exec-in content write --uri content://io.pureg.fix5555.chave/adbkey < "$ADBKEY" || true
  ESTADO_CHAVE=""
  for _ in 1 2 3 4 5 6; do
    ESTADO_CHAVE="$(adb -s "$SERIAL" shell content query --uri content://io.pureg.fix5555.chave/adbkey 2>/dev/null || true)"
    case "$ESTADO_CHAVE" in
      *presente=1*origem=importada*) break ;;
    esac
    sleep 0.5
  done
  if ! printf '%s' "$ESTADO_CHAVE" | grep -q 'origem=importada'; then
    adb -s "$SERIAL" shell content write --uri content://io.pureg.fix5555.chave/adbkey < "$ADBKEY" || true
    sleep 1
    ESTADO_CHAVE="$(adb -s "$SERIAL" shell content query --uri content://io.pureg.fix5555.chave/adbkey 2>/dev/null || true)"
  fi
  echo "Estado da chave na box: $ESTADO_CHAVE"
else
  echo "3/4 Aviso: $ADBKEY não encontrado; a app irá gerar uma chave própria."
fi

echo "4/4 A abrir a aplicação PureG Fix5555 na box..."
adb -s "$SERIAL" shell am start -n io.pureg.fix5555/.MainActivity

echo "Configuração concluída."
