package io.porta5555;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ecrã principal da aplicação Porta 5555 (adaptado para comando de TV e toque).
 */
public class MainActivity extends Activity implements AtivadorPorta.Listener {
    private final AtomicBoolean ocupado = new AtomicBoolean(false);

    private LinearLayout cartaoEstado;
    private TextView txtEstadoTitulo;
    private TextView txtEstadoMsg;
    private TextView txtComandoAdb;
    private TextView txtPermissao;
    private TextView txtChave;
    private TextView txtPortaAtual;
    private Button btnVerificar;
    private Button btnTestarTls;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PortaJobService.agendarObservacao(this);
        construirInterface();
        atualizarVista(AtivadorPorta.estadoAtual());

        if (AtivadorPorta.estadoAtual().fase == AtivadorPorta.Fase.A_VERIFICAR) {
            executarEmFundo(false, false);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        AtivadorPorta.registarListener(this);
        atualizarVista(AtivadorPorta.estadoAtual());
    }

    @Override protected void onResume() {
        super.onResume();
        atualizarVista(AtivadorPorta.estadoAtual());
    }

    @Override protected void onStop() {
        AtivadorPorta.removerListener(this);
        super.onStop();
    }

    @Override public void aoMudarEstado(AtivadorPorta.Estado estado) {
        atualizarVista(estado);
    }

    private void executarEmFundo(boolean forcarTls, boolean permitirPedidoEcran) {
        if (!ocupado.compareAndSet(false, true)) return;
        atualizarBotoes();
        new Thread(() -> {
            try {
                AtivadorPorta.garantirPorta5555(getApplicationContext(), forcarTls, permitirPedidoEcran);
            } finally {
                ocupado.set(false);
                runOnUiThread(() -> {
                    atualizarBotoes();
                    atualizarVista(AtivadorPorta.estadoAtual());
                });
            }
        }, "Porta5555-UI").start();
    }

    private void atualizarBotoes() {
        boolean livre = !ocupado.get();
        if (btnVerificar != null) btnVerificar.setEnabled(livre);
        if (btnTestarTls != null) btnTestarTls.setEnabled(livre);
    }

    private void atualizarVista(AtivadorPorta.Estado estado) {
        if (txtEstadoTitulo == null) return;

        int fundo;
        int borda;
        String tituloEstado;
        switch (estado.fase) {
            case ATIVA:
                fundo = 0xFF133827;
                borda = 0xFF2AD17B;
                tituloEstado = "ATIVA — Porta 5555 aberta";
                break;
            case A_VERIFICAR:
            case A_ATIVAR:
                fundo = 0xFF332A12;
                borda = 0xFFF2B84B;
                tituloEstado = "A PROCESSAR...";
                break;
            case ACAO_NECESSARIA:
                fundo = 0xFF3C2512;
                borda = 0xFFF59E42;
                tituloEstado = "AÇÃO NECESSÁRIA";
                break;
            default:
                fundo = 0xFF3C1B1E;
                borda = 0xFFF06464;
                tituloEstado = "ERRO";
                break;
        }

        cartaoEstado.setBackground(caixa(fundo, borda, 2, 14));
        txtEstadoTitulo.setText(tituloEstado + "  (" + estado.hora + ")");
        txtEstadoTitulo.setTextColor(borda);
        txtEstadoMsg.setText(estado.mensagem);

        String ip = AtivadorPorta.obterIpLocal();
        String host = ip.isEmpty() ? "<IP_DA_BOX>" : ip;
        txtComandoAdb.setText("No computador:  adb connect " + host + ":5555");

        boolean perm = AtivadorPorta.temPermissaoSettings(this);
        txtPermissao.setText("Permissão WRITE_SECURE_SETTINGS:  " + (perm ? "Concedida" : "Pendente"));
        txtPermissao.setTextColor(perm ? 0xFF7BE8A8 : 0xFFF5B673);

        String origem = CofreChaves.origem(this);
        String impressao = CofreChaves.impressaoCurta(this);
        String estadoChave = "nenhuma".equals(origem)
                ? "Ainda não criada"
                : origem + "  [" + impressao + "]";
        txtChave.setText("Chave ADB interna:  " + estadoChave);

        String prop = AtivadorPorta.lerPropriedade("service.adb.tcp.port");
        String textoProp = prop.isEmpty() ? "(não definida / bloqueada)" : prop;
        txtPortaAtual.setText("Propriedade service.adb.tcp.port:  " + textoProp);
    }

    private void construirInterface() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0F141C);
        scroll.setFillViewport(true);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(36);
        int padV = dp(28);
        raiz.setPadding(padH, padV, padH, padV);

        TextView titulo = new TextView(this);
        titulo.setText("Porta 5555");
        titulo.setTextColor(Color.WHITE);
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        raiz.addView(titulo);

        TextView subtitulo = new TextView(this);
        subtitulo.setText("Mantém o ADB ativo na porta fixa 5555 após reiniciar a box.");
        subtitulo.setTextColor(0xFF9FB0C7);
        subtitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        subtitulo.setPadding(0, dp(4), 0, dp(18));
        raiz.addView(subtitulo);

        cartaoEstado = new LinearLayout(this);
        cartaoEstado.setOrientation(LinearLayout.VERTICAL);
        cartaoEstado.setPadding(dp(20), dp(16), dp(20), dp(16));
        cartaoEstado.setBackground(caixa(0xFF18212E, 0xFF33445C, 2, 14));

        txtEstadoTitulo = new TextView(this);
        txtEstadoTitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        txtEstadoTitulo.setTypeface(Typeface.DEFAULT_BOLD);
        cartaoEstado.addView(txtEstadoTitulo);

        txtEstadoMsg = new TextView(this);
        txtEstadoMsg.setTextColor(0xFFE9EFF7);
        txtEstadoMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        txtEstadoMsg.setPadding(0, dp(6), 0, dp(10));
        cartaoEstado.addView(txtEstadoMsg);

        txtComandoAdb = new TextView(this);
        txtComandoAdb.setTextColor(0xFFB7D6FF);
        txtComandoAdb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        txtComandoAdb.setTypeface(Typeface.MONOSPACE);
        cartaoEstado.addView(txtComandoAdb);

        raiz.addView(cartaoEstado, margensInferiores(dp(16)));

        LinearLayout cartaoInfo = new LinearLayout(this);
        cartaoInfo.setOrientation(LinearLayout.VERTICAL);
        cartaoInfo.setPadding(dp(20), dp(16), dp(20), dp(16));
        cartaoInfo.setBackground(caixa(0xFF18212E, 0xFF2B3A4E, 1, 14));

        TextView tituloInfo = new TextView(this);
        tituloInfo.setText("Diagnóstico do sistema");
        tituloInfo.setTextColor(Color.WHITE);
        tituloInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tituloInfo.setTypeface(Typeface.DEFAULT_BOLD);
        tituloInfo.setPadding(0, 0, 0, dp(8));
        cartaoInfo.addView(tituloInfo);

        txtPermissao = linhaDiagnostico();
        txtChave = linhaDiagnostico();
        txtPortaAtual = linhaDiagnostico();
        cartaoInfo.addView(txtPermissao);
        cartaoInfo.addView(txtChave);
        cartaoInfo.addView(txtPortaAtual);

        raiz.addView(cartaoInfo, margensInferiores(dp(20)));

        btnVerificar = criarBotao("Verificar / Ativar Porta 5555");
        btnVerificar.setOnClickListener(v -> executarEmFundo(false, true));
        raiz.addView(btnVerificar, margensInferiores(dp(12)));

        btnTestarTls = criarBotao("Testar Reativação via Depuração sem fios (TLS -> 5555)");
        btnTestarTls.setOnClickListener(v -> executarEmFundo(true, false));
        raiz.addView(btnTestarTls);

        scroll.addView(raiz);
        setContentView(scroll);
        btnVerificar.requestFocus();
    }

    private TextView linhaDiagnostico() {
        TextView tv = new TextView(this);
        tv.setTextColor(0xFFD0DCEB);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(0, dp(3), 0, dp(3));
        return tv;
    }

    private Button criarBotao(String texto) {
        Button b = new Button(this);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(18), dp(14), dp(18), dp(14));
        b.setFocusable(true);
        b.setFocusableInTouchMode(false);
        aplicarEstiloBotao(b, false);
        b.setOnFocusChangeListener((View v, boolean hasFocus) -> aplicarEstiloBotao(b, hasFocus));
        return b;
    }

    private void aplicarEstiloBotao(Button b, boolean focado) {
        if (focado) {
            b.setBackground(caixa(0xFF2B4D78, 0xFF66B2FF, 3, 12));
        } else {
            b.setBackground(caixa(0xFF1F344D, 0xFF365378, 1, 12));
        }
    }

    private GradientDrawable caixa(int corFundo, int corBorda, int larguraBordaDp, int raioDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(corFundo);
        gd.setStroke(dp(larguraBordaDp), corBorda);
        gd.setCornerRadius(dp(raioDp));
        return gd;
    }

    private LinearLayout.LayoutParams margensInferiores(int inferiorPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = inferiorPx;
        return lp;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
