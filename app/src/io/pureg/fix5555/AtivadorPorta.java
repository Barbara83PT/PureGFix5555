package io.pureg.fix5555;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Orquestra a verificação e reativação da porta ADB 5555 no próprio dispositivo.
 */
final class AtivadorPorta {
    private static final String TAG = "PureGFix5555";
    private static final String SETTING_ADB_WIFI = "adb_wifi_enabled";
    private static final String SETTING_ALLOWED_TIME = "adb_allowed_connection_time";

    enum Fase {
        A_VERIFICAR,
        ATIVA,
        A_ATIVAR,
        ACAO_NECESSARIA,
        ERRO
    }

    static final class Estado {
        final Fase fase;
        final String mensagem;
        final String hora;

        Estado(Fase fase, String mensagem, String hora) {
            this.fase = fase;
            this.mensagem = mensagem;
            this.hora = hora;
        }
    }

    interface Listener {
        void aoMudarEstado(Estado estado);
    }

    private static final Handler PRINCIPAL = new Handler(Looper.getMainLooper());
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Estado estadoAtual = new Estado(
            Fase.A_VERIFICAR,
            "Pronto a verificar o estado da porta 5555.",
            horaAtual());

    private AtivadorPorta() {}

    static Estado estadoAtual() {
        return estadoAtual;
    }

    static void registarListener(Listener l) {
        if (l != null && !LISTENERS.contains(l)) LISTENERS.add(l);
    }

    static void removerListener(Listener l) {
        LISTENERS.remove(l);
    }

    private static void atualizarEstado(Fase fase, String mensagem) {
        Estado novo = new Estado(fase, mensagem, horaAtual());
        estadoAtual = novo;
        Log.i(TAG, "[" + fase + "] " + mensagem);
        PRINCIPAL.post(() -> {
            for (Listener l : LISTENERS) {
                try {
                    l.aoMudarEstado(novo);
                } catch (Exception ignored) {}
            }
        });
    }

    private static String horaAtual() {
        return new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
    }

    static boolean temPermissaoSettings(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean porta5555Aberta() {
        int cmd = DescobridorPorta.primeiroComandoAdb("127.0.0.1", 5555, 1500);
        return cmd == AdbLigacao.AUTH || cmd == AdbLigacao.CNXN || cmd == AdbLigacao.STLS;
    }

    static String lerPropriedade(String chave) {
        try {
            Process p = new ProcessBuilder("getprop", chave).redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String linha = br.readLine();
                p.waitFor();
                return linha == null ? "" : linha.trim();
            }
        } catch (Exception e) {
            return "";
        }
    }

    static String obterIpLocal() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) return "";
            for (NetworkInterface nif : Collections.list(interfaces)) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                String nome = nif.getName();
                if (nome.startsWith("tun") || nome.startsWith("ppp")) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress() && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    static synchronized boolean garantirPorta5555(Context c, boolean forcarReativacaoTls, boolean permitirPedidoEcran) {
        Context appCtx = c.getApplicationContext();
        ContentResolver cr = appCtx.getContentResolver();
        boolean temPermissao = temPermissaoSettings(appCtx);

        if (!forcarReativacaoTls) {
            atualizarEstado(Fase.A_VERIFICAR, "A verificar se a porta 5555 já está aberta...");
            if (porta5555Aberta()) {
                if (temPermissao) {
                    try {
                        Settings.Global.putLong(cr, SETTING_ALLOWED_TIME, 0L);
                    } catch (Exception ignored) {}
                }
                if (permitirPedidoEcran) {
                    try (AdbLigacao adb = AdbLigacao.ligar(
                            CofreChaves.obter(appCtx),
                            "127.0.0.1",
                            5555,
                            45_000,
                            () -> atualizarEstado(Fase.ACAO_NECESSARIA,
                                    "Aceite no ecrã «Permitir a depuração USB?» (marque Sempre permitir)."))) {
                        adb.servico("shell:echo ok");
                    } catch (AdbLigacao.ChaveNaoAutorizada e) {
                        atualizarEstado(Fase.ACAO_NECESSARIA, e.getMessage());
                        return false;
                    } catch (IOException e) {
                        Log.w(TAG, "Verificação da porta 5555: " + e.getMessage());
                    }
                }
                atualizarEstado(Fase.ATIVA, "Porta 5555 ativa e pronta a receber ligações.");
                return true;
            }
        }

        atualizarEstado(Fase.A_ATIVAR, "A ativar a Depuração sem fios...");
        if (temPermissao) {
            try {
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1);
                Settings.Global.putLong(cr, SETTING_ALLOWED_TIME, 0L);
                Settings.Global.putInt(cr, SETTING_ADB_WIFI, 1);
            } catch (Exception e) {
                Log.w(TAG, "Erro ao escrever definições ADB: " + e.getMessage());
            }
        }

        if (!esperarRedeLocal(appCtx, 20_000)) {
            atualizarEstado(Fase.ERRO, "Sem rede Wi-Fi ou Ethernet ligada para ativar a Depuração sem fios.");
            return false;
        }

        atualizarEstado(Fase.A_ATIVAR, "A procurar a porta da Depuração sem fios...");
        int portaTls = DescobridorPorta.procurar(appCtx);
        if (portaTls <= 0 && temPermissao) {
            atualizarEstado(Fase.A_ATIVAR, "A reiniciar a Depuração sem fios para obter uma nova porta...");
            try {
                Settings.Global.putInt(cr, SETTING_ADB_WIFI, 0);
                dormir(800);
                Settings.Global.putInt(cr, SETTING_ADB_WIFI, 1);
                dormir(2500);
            } catch (Exception ignored) {}
            portaTls = DescobridorPorta.procurar(appCtx);
        }

        if (portaTls <= 0) {
            if (!temPermissao) {
                atualizarEstado(Fase.ACAO_NECESSARIA,
                        "Falta conceder a permissão WRITE_SECURE_SETTINGS. Execute tools/configurar-box.sh no computador.");
            } else {
                atualizarEstado(Fase.ERRO,
                        "Não foi encontrada a porta da Depuração sem fios. Verifique se a opção está ativa na TV.");
            }
            return false;
        }

        atualizarEstado(Fase.A_ATIVAR, "A enviar tcpip:5555 através da porta TLS " + portaTls + "...");
        try (AdbLigacao adb = AdbLigacao.ligar(CofreChaves.obter(appCtx), "127.0.0.1", portaTls, 0, null)) {
            adb.servico("tcpip:5555");
        } catch (AdbLigacao.ChaveNaoAutorizada e) {
            atualizarEstado(Fase.ACAO_NECESSARIA,
                    "A chave da aplicação ainda não está autorizada na Depuração sem fios. Execute tools/configurar-box.sh no computador.");
            return false;
        } catch (IOException e) {
            atualizarEstado(Fase.ERRO, "Falha ao comunicar com a Depuração sem fios: " + e.getMessage());
            return false;
        }

        long limite = System.currentTimeMillis() + 6000;
        boolean aberta = false;
        while (System.currentTimeMillis() < limite) {
            if (porta5555Aberta()) {
                aberta = true;
                break;
            }
            dormir(500);
        }

        if (!aberta) {
            atualizarEstado(Fase.ERRO, "O comando tcpip:5555 foi enviado, mas a porta 5555 não respondeu a tempo.");
            return false;
        }

        if (temPermissao) {
            dormir(1000);
            try {
                Settings.Global.putInt(cr, SETTING_ADB_WIFI, 1);
            } catch (Exception ignored) {}
        }

        atualizarEstado(Fase.ATIVA, "Porta 5555 ativada automaticamente (via porta TLS " + portaTls + ").");
        return true;
    }

    private static boolean esperarRedeLocal(Context c, long timeoutMs) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        long limite = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < limite) {
            if (temRedeWifiOuEthernet(cm)) return true;
            dormir(500);
        }
        return temRedeWifiOuEthernet(cm);
    }

    @SuppressWarnings("deprecation")
    private static boolean temRedeWifiOuEthernet(ConnectivityManager cm) {
        try {
            Network[] redes = cm.getAllNetworks();
            if (redes == null) return false;
            for (Network rede : redes) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(rede);
                if (nc == null) continue;
                if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
