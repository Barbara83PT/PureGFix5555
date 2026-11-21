package io.pureg.fix5555;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

/**
 * Observa alterações em {@code Settings.Global.adb_wifi_enabled} através do {@link JobScheduler}.
 * Sempre que o utilizador ligar a Depuração sem fios nas Definições da TV após um reinício,
 * o sistema acorda este serviço para fixar automaticamente a porta 5555.
 */
public class PortaJobService extends JobService {
    private static final String TAG = "PureGFix5555";
    private static final int JOB_ID = 555501;
    private static final Handler PRINCIPAL = new Handler(Looper.getMainLooper());

    private volatile boolean parado;

    static void agendarObservacao(Context context) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        try {
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, PortaJobService.class))
                    .addTriggerContentUri(new JobInfo.TriggerContentUri(
                            Settings.Global.getUriFor("adb_wifi_enabled"), 0))
                    .setTriggerContentUpdateDelay(200)
                    .setTriggerContentMaxDelay(1000)
                    .build();
            int res = js.schedule(job);
            Log.i(TAG, "Observação de adb_wifi_enabled agendada (resultado=" + res + ").");
        } catch (Exception e) {
            Log.w(TAG, "Não foi possível agendar PortaJobService: " + e.getMessage());
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        parado = false;
        final Context appCtx = getApplicationContext();

        new Thread(() -> {
            try {
                int wifiAdb = Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0);
                Log.i(TAG, "PortaJobService disparado (adb_wifi_enabled=" + wifiAdb + ").");
                if (wifiAdb == 1) {
                    for (int tentativa = 1; tentativa <= 3 && !parado; tentativa++) {
                        boolean ok = AtivadorPorta.garantirPorta5555(appCtx, false, false);
                        if (ok) break;
                        if (AtivadorPorta.estadoAtual().fase == AtivadorPorta.Fase.ACAO_NECESSARIA) break;
                        if (tentativa < 3 && !parado) {
                            try {
                                Thread.sleep(1500);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                        }
                    }
                }
            } finally {
                jobFinished(params, false);
                PRINCIPAL.postDelayed(() -> agendarObservacao(appCtx), 250);
            }
        }, "PureGFix5555-Job").start();

        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        parado = true;
        final Context appCtx = getApplicationContext();
        PRINCIPAL.postDelayed(() -> agendarObservacao(appCtx), 250);
        return false;
    }
}
