package io.pureg.fix5555;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Serviço em primeiro plano que garante a ativação da porta 5555 no arranque da box
 * (ou quando solicitado pela interface) e termina logo de seguida.
 */
public class ServicoPorta extends Service {
    private static final String TAG = "PureGFix5555";
    private static final String CANAL_ID = "pureg_fix5555_estado";
    private static final int NOTIF_ID = 5555;
    private static final long JANELA_OBSERVADOR_MS = 10L * 60_000L;
    static final String EXTRA_FORCAR_TLS = "forcar_tls";

    private static final AtomicBoolean A_EXECUTAR = new AtomicBoolean(false);
    private static final Handler PRINCIPAL = new Handler(Looper.getMainLooper());
    private static ContentObserver observadorAtivo;
    private static Runnable tarefaExpiraObservador;

    @Override public void onCreate() {
        super.onCreate();
        garantirCanal();
        PortaJobService.agendarObservacao(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        boolean forcarTls = intent != null && intent.getBooleanExtra(EXTRA_FORCAR_TLS, false);
        startForeground(NOTIF_ID, criarNotificacao(
                forcarTls ? "A testar reativação via Depuração sem fios..." : "A verificar a porta 5555..."));

        if (!A_EXECUTAR.compareAndSet(false, true)) {
            Log.i(TAG, "Verificação já em curso; pedido ignorado.");
            return START_NOT_STICKY;
        }

        new Thread(() -> {
            boolean sucesso = false;
            try {
                for (int tentativa = 1; tentativa <= 3; tentativa++) {
                    sucesso = AtivadorPorta.garantirPorta5555(getApplicationContext(), forcarTls, false);
                    if (sucesso) break;
                    if (AtivadorPorta.estadoAtual().fase == AtivadorPorta.Fase.ACAO_NECESSARIA) break;
                    if (tentativa < 3) {
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
                if (sucesso) {
                    desregistarObservador(getApplicationContext());
                } else {
                    registarObservadorTemporario(getApplicationContext());
                }
            } finally {
                A_EXECUTAR.set(false);
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) {
                    int wifiAdb = Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0);
                    String textoFinal;
                    if (sucesso) {
                        textoFinal = "Porta 5555 ativa";
                    } else if (wifiAdb == 0) {
                        textoFinal = "A aguardar que ative a Depuração sem fios...";
                    } else {
                        textoFinal = AtivadorPorta.estadoAtual().mensagem;
                    }
                    nm.notify(NOTIF_ID, criarNotificacao(textoFinal));
                }
                stopForeground(STOP_FOREGROUND_DETACH);
                stopSelf(startId);
            }
        }, "PureGFix5555-Worker").start();

        return START_NOT_STICKY;
    }

    private static synchronized void registarObservadorTemporario(Context appCtx) {
        if (observadorAtivo != null) return;
        Uri uri = Settings.Global.getUriFor("adb_wifi_enabled");
        if (uri == null) return;
        observadorAtivo = new ContentObserver(PRINCIPAL) {
            @Override public void onChange(boolean selfChange) {
                int wifiAdb = Settings.Global.getInt(appCtx.getContentResolver(), "adb_wifi_enabled", 0);
                Log.i(TAG, "ContentObserver detetou adb_wifi_enabled=" + wifiAdb);
                if (wifiAdb == 1 && A_EXECUTAR.compareAndSet(false, true)) {
                    new Thread(() -> {
                        boolean ok = false;
                        try {
                            for (int i = 1; i <= 3; i++) {
                                ok = AtivadorPorta.garantirPorta5555(appCtx, false, false);
                                if (ok) break;
                                try { Thread.sleep(1500); } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    break;
                                }
                            }
                            if (ok) desregistarObservador(appCtx);
                        } finally {
                            A_EXECUTAR.set(false);
                        }
                    }, "PureGFix5555-Observer").start();
                }
            }
        };
        appCtx.getContentResolver().registerContentObserver(uri, false, observadorAtivo);
        tarefaExpiraObservador = () -> desregistarObservador(appCtx);
        PRINCIPAL.postDelayed(tarefaExpiraObservador, JANELA_OBSERVADOR_MS);
        Log.i(TAG, "ContentObserver registado em adb_wifi_enabled durante 10 minutos.");
    }

    private static synchronized void desregistarObservador(Context appCtx) {
        if (tarefaExpiraObservador != null) {
            PRINCIPAL.removeCallbacks(tarefaExpiraObservador);
            tarefaExpiraObservador = null;
        }
        if (observadorAtivo != null) {
            try {
                appCtx.getContentResolver().unregisterContentObserver(observadorAtivo);
            } catch (Exception ignored) {}
            observadorAtivo = null;
        }
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void garantirCanal() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel canal = new NotificationChannel(
                CANAL_ID,
                "PureG Fix5555",
                NotificationManager.IMPORTANCE_LOW);
        canal.setDescription("Estado da ativação automática da porta ADB 5555");
        canal.setShowBadge(false);
        nm.createNotificationChannel(canal);
    }

    private Notification criarNotificacao(String texto) {
        Intent abrir = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                0,
                abrir,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CANAL_ID)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("PureG Fix5555")
                .setContentText(texto)
                .setContentIntent(pi)
                .setOnlyAlertOnce(true)
                .build();
    }
}
