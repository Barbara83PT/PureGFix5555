package io.porta5555;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Serviço em primeiro plano que garante a ativação da porta 5555 no arranque da box
 * (ou quando solicitado pela interface) e termina logo de seguida.
 */
public class ServicoPorta extends Service {
    private static final String TAG = "Porta5555";
    private static final String CANAL_ID = "porta5555_estado";
    private static final int NOTIF_ID = 5555;
    static final String EXTRA_FORCAR_TLS = "forcar_tls";

    private static final AtomicBoolean A_EXECUTAR = new AtomicBoolean(false);

    @Override public void onCreate() {
        super.onCreate();
        garantirCanal();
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
            } finally {
                A_EXECUTAR.set(false);
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) {
                    String textoFinal = sucesso
                            ? "Porta 5555 ativa"
                            : AtivadorPorta.estadoAtual().mensagem;
                    nm.notify(NOTIF_ID, criarNotificacao(textoFinal));
                }
                stopForeground(STOP_FOREGROUND_DETACH);
                stopSelf(startId);
            }
        }, "Porta5555-Worker").start();

        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void garantirCanal() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel canal = new NotificationChannel(
                CANAL_ID,
                "Porta 5555",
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
                .setContentTitle("Porta 5555")
                .setContentText(texto)
                .setContentIntent(pi)
                .setOnlyAlertOnce(true)
                .build();
    }
}
