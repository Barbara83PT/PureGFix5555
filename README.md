# PureG Fix5555

Aplicação Android leve para **Android TV / Google TV** (incluindo Chromecast 4K) que reativa automaticamente o servidor ADB na porta fixa **5555** após cada reinício do dispositivo, sem necessitar de *root* nem de um computador ligado.

Segue o **PureG Design System**: fundo preto absoluto OLED (`#000000`), interface *frameless*, ícones 2D planos com fundo transparente (`#00000000`) e navegação completa por comando D-Pad.

## Como funciona

Nos dispositivos Android recentes, o comando `adb tcpip 5555` não persiste após um reinício completo. Quando a box arranca:

1. O `ArranqueReceiver` inicia o serviço `ServicoPorta` em primeiro plano.
2. Se a porta `5555` já estiver aberta, confirma o estado e termina.
3. Caso contrário, ativa a Depuração sem fios (`adb_wifi_enabled = 1`), descobre a porta TLS local (`_adb-tls-connect._tcp`) via mDNS (`NsdManager`) ou varrimento em `127.0.0.1`.
4. Autentica-se por TLS 1.3 diretamente no `adbd` local usando a chave ADB autorizada guardada no cofre privado da aplicação.
5. Envia o comando `tcpip:5555`, confirma que a porta `5555` ficou à escuta e termina o serviço.

## Compilar e assinar

Requisitos:
- JDK 17+
- Android SDK (`build-tools` e plataforma `android-33` ou superior, com `ANDROID_HOME` definido ou instalado em `~/Android/Sdk`)

```bash
./build.sh
```

Gera o ficheiro `PureGFix5555.apk`:
- Localmente, procura automaticamente `~/.pureg-assinaturas/pureg-fix5555/signing.properties` (ou as variáveis `PURE_G_KEYSTORE`, `PURE_G_KEYSTORE_PASS` e `PURE_G_KEY_ALIAS`) para assinar com a chave oficial.
- No GitHub Actions (`.github/workflows/build.yml`), assina automaticamente utilizando os *GitHub Secrets* `PURE_G_KEYSTORE_BASE64`, `PURE_G_KEYSTORE_PASS` e `PURE_G_KEY_ALIAS`.
- Sem configuração de assinatura, utiliza uma chave local temporária de teste (`pureg-fix5555-local.keystore`).

## Instalar e configurar na box (uma única vez)

Com a box já acessível por `adb` e emparelhada com o computador:

```bash
bash tools/configurar-box.sh 192.0.2.10
```

O script:
1. Instala `PureGFix5555.apk`.
2. Concede `android.permission.WRITE_SECURE_SETTINGS` para permitir ligar a Depuração sem fios automaticamente.
3. Adiciona isenções de otimização de bateria e execução em segundo plano.
4. Importa a chave `~/.android/adbkey` já emparelhada para o armazenamento privado da aplicação através do `ContentProvider` (`content://io.pureg.fix5555.chave/adbkey`), acessível apenas ao utilizador `adb` (`UID 2000`) ou `root`.
5. Inicia o serviço para validar imediatamente a porta `5555`.

Depois da configuração inicial, pode ligar-se à box a partir do computador com:

```bash
adb connect 192.0.2.10:5555
```

## Notas de segurança

- A chave privada ADB fica apenas no armazenamento privado da aplicação (`io.pureg.fix5555`) e nunca é exposta em registos nem a outras aplicações (`ChaveProvider` restringe todas as chamadas a `UID 2000` / `UID 0`).
- A porta `5555` continua protegida pela autenticação RSA padrão do ADB (apenas computadores previamente autorizados conseguem aceder). Utilize apenas em redes locais de confiança.
