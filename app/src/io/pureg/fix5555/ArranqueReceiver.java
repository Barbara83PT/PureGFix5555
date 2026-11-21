package io.pureg.fix5555;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.UserManager;
import android.util.Log;

/**
 * Arranca o {@link ServicoPorta} quando a box inicia ou quando a aplicação é atualizada.
 */
public class ArranqueReceiver extends BroadcastReceiver {
    private static final String TAG = "PureGFix5555";

    @Override public void onReceive(Context context, Intent intent) {
        String acao = intent == null ? "" : String.valueOf(intent.getAction());
        Log.i(TAG, "Evento recebido: " + acao);

        UserManager um = context.getSystemService(UserManager.class);
        if (um != null && !um.isUserUnlocked()) {
            Log.i(TAG, "Utilizador ainda bloqueado; a aguardar BOOT_COMPLETED.");
            return;
        }

        PortaJobService.agendarObservacao(context);

        try {
            Intent svc = new Intent(context, ServicoPorta.class);
            context.startForegroundService(svc);
        } catch (Exception e) {
            Log.e(TAG, "Não foi possível iniciar o serviço no arranque: " + e.getMessage());
        }
    }
}
