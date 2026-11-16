# Porta 5555

Aplicação Android leve para **Android TV / Google TV** (incluindo Chromecast 4K) que reativa automaticamente o servidor ADB na porta fixa **5555** após cada reinício do dispositivo, sem necessitar de *root* nem de um computador ligado.

## Como funciona

Nos dispositivos Android recentes, o comando `adb tcpip 5555` não persiste após um reinício completo. Quando a box arranca:

1. O `ArranqueReceiver` inicia o serviço `ServicoPorta` em primeiro plano.
2. Se a porta `5555` já estiver aberta, confirma o estado e termina.
3. Caso contrário, ativa a Depuração sem fios (`adb_wifi_enabled = 1`), descobre a porta TLS local (`_adb-tls-connect._tcp`) via mDNS (`NsdManager`) ou varrimento em `127.0.0.1`.
4. Autentica-se por TLS 1.3 diretamente no `adbd` local usando a chave ADB autorizada guardada no cofre privado da aplicação.
5. Envia o comando `tcpip:5555`, confirma que a porta `5555` ficou à escuta e termina o serviço.

## Compilar

Requisitos:
- JDK 17+
- Android SDK (`build-tools` e plataforma `android-34`, com `ANDROID_HOME` definido ou instalado em `~/Android/Sdk`)

```bash
./build.sh
```

Gera o ficheiro `Porta5555.apk` assinado com uma chave local de teste (`porta5555-local.keystore`).

## Instalar e configurar na box (uma única vez)

Com a box já acessível por `adb` e emparelhada com o computador:

```bash
bash tools/configurar-box.sh 192.0.2.10
```

O script:
1. Instala `Porta5555.apk`.
2. Concede `android.permission.WRITE_SECURE_SETTINGS` para permitir ligar a Depuração sem fios automaticamente.
3. Adiciona isenções de otimização de bateria e execução em segundo plano.
4. Importa a chave `~/.android/adbkey` já emparelhada para o armazenamento privado da aplicação através do `ContentProvider` (`content://io.porta5555.chave/adbkey`), acessível apenas ao utilizador `adb` (`UID 2000`) ou `root`.
5. Inicia o serviço para validar imediatamente a porta `5555`.

Depois da configuração inicial, pode ligar-se à box a partir do computador com:

```bash
adb connect 192.0.2.10:5555
```

## Notas de segurança

- A chave privada ADB fica apenas no armazenamento privado da aplicação e nunca é exposta em registos nem a outras aplicações (`ChaveProvider` restringe todas as chamadas a `UID 2000` / `UID 0`).
- A porta `5555` continua protegida pela autenticação RSA padrão do ADB (apenas computadores previamente autorizados conseguem aceder). Utilize apenas em redes locais de confiança.
