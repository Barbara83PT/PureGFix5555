package io.pureg.fix5555;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ecrã principal da aplicação PureG Fix5555 (PureG 2D OLED frameless, 100% D-Pad e toque).
 */
public class MainActivity extends Activity implements AtivadorPorta.Listener {
    private static final int COR_FUNDO = 0xFF000000;
    private static final int COR_BRANCO = 0xFFFFFFFF;
    private static final int COR_GELO = 0xFFEDF2FF;
    private static final int COR_SECUNDARIO = 0xFF8A8D93;
    private static final int COR_ROXO = 0xFF5E24B6;
    private static final int COR_COBALTO = 0xFF3358F4;
    private static final int COR_MAGENTA = 0xFFE028B6;
    private static final int COR_CORAL = 0xFFFF7866;
    private static final int COR_TURQUESA = 0xFF2AD5E8;
    private static final int COR_LINHA_SUAVE = 0x1FFFFFFF;
    private static final int COR_FOCO_FUNDO = 0x12FFFFFF;

    private final AtomicBoolean ocupado = new AtomicBoolean(false);

    private View barraEstado;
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
        }, "PureGFix5555-UI").start();
    }

    private void atualizarBotoes() {
        boolean livre = !ocupado.get();
        if (btnVerificar != null) btnVerificar.setEnabled(livre);
        if (btnTestarTls != null) btnTestarTls.setEnabled(livre);
    }

    private void atualizarVista(AtivadorPorta.Estado estado) {
        if (txtEstadoTitulo == null) return;

        int corAcento;
        String tituloEstado;
        switch (estado.fase) {
            case ATIVA:
                corAcento = COR_TURQUESA;
                tituloEstado = "ATIVA — Porta 5555 aberta";
                break;
            case A_VERIFICAR:
            case A_ATIVAR:
                corAcento = COR_COBALTO;
                tituloEstado = "A PROCESSAR...";
                break;
            case ACAO_NECESSARIA:
                corAcento = COR_CORAL;
                tituloEstado = "AÇÃO NECESSÁRIA";
                break;
            default:
                corAcento = COR_MAGENTA;
                tituloEstado = "ERRO";
                break;
        }

        barraEstado.setBackgroundColor(corAcento);
        txtEstadoTitulo.setText(tituloEstado + "  (" + estado.hora + ")");
        txtEstadoTitulo.setTextColor(corAcento);
        txtEstadoMsg.setText(estado.mensagem);

        String ip = AtivadorPorta.obterIpLocal();
        String host = ip.isEmpty() ? "<IP_DA_BOX>" : ip;
        txtComandoAdb.setText("No computador:  adb connect " + host + ":5555");

        boolean perm = AtivadorPorta.temPermissaoSettings(this);
        txtPermissao.setText("Permissão WRITE_SECURE_SETTINGS:  " + (perm ? "Concedida" : "Pendente"));
        txtPermissao.setTextColor(perm ? COR_TURQUESA : COR_CORAL);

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
        scroll.setBackgroundColor(COR_FUNDO);
        scroll.setFillViewport(true);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(COR_FUNDO);
        raiz.setPadding(dp(36), dp(28), dp(36), dp(24));

        TextView titulo = new TextView(this);
        SpannableStringBuilder marca = new SpannableStringBuilder("PureG Fix5555");
        marca.setSpan(new StyleSpan(Typeface.BOLD), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        marca.setSpan(new ForegroundColorSpan(COR_BRANCO), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        marca.setSpan(new ForegroundColorSpan(COR_SECUNDARIO), 5, marca.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        titulo.setText(marca);
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        raiz.addView(titulo);

        TextView subtitulo = new TextView(this);
        subtitulo.setText("Mantém o ADB ativo na porta fixa 5555 após reiniciar a box.");
        subtitulo.setTextColor(COR_SECUNDARIO);
        subtitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        subtitulo.setPadding(0, dp(4), 0, dp(16));
        raiz.addView(subtitulo);

        View barraFluxo = new View(this);
        barraFluxo.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{COR_ROXO, COR_COBALTO, COR_MAGENTA, COR_CORAL}));
        LinearLayout.LayoutParams lpFluxo = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(2));
        lpFluxo.bottomMargin = dp(18);
        raiz.addView(barraFluxo, lpFluxo);

        LinearLayout blocoEstado = new LinearLayout(this);
        blocoEstado.setOrientation(LinearLayout.HORIZONTAL);

        barraEstado = new View(this);
        barraEstado.setBackgroundColor(COR_COBALTO);
        blocoEstado.addView(barraEstado, new LinearLayout.LayoutParams(
                dp(3), LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout colEstado = new LinearLayout(this);
        colEstado.setOrientation(LinearLayout.VERTICAL);
        colEstado.setPadding(dp(16), dp(2), 0, dp(2));

        txtEstadoTitulo = new TextView(this);
        txtEstadoTitulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        txtEstadoTitulo.setTypeface(Typeface.DEFAULT_BOLD);
        colEstado.addView(txtEstadoTitulo);

        txtEstadoMsg = new TextView(this);
        txtEstadoMsg.setTextColor(COR_GELO);
        txtEstadoMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        txtEstadoMsg.setPadding(0, dp(6), 0, dp(8));
        colEstado.addView(txtEstadoMsg);

        txtComandoAdb = new TextView(this);
        txtComandoAdb.setTextColor(COR_TURQUESA);
        txtComandoAdb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        txtComandoAdb.setTypeface(Typeface.MONOSPACE);
        colEstado.addView(txtComandoAdb);

        blocoEstado.addView(colEstado, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        raiz.addView(blocoEstado);

        raiz.addView(criarDivisor());

        TextView tituloInfo = new TextView(this);
        tituloInfo.setText("DIAGNÓSTICO DO SISTEMA");
        tituloInfo.setTextColor(COR_SECUNDARIO);
        tituloInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tituloInfo.setLetterSpacing(0.08f);
        tituloInfo.setPadding(0, 0, 0, dp(8));
        raiz.addView(tituloInfo);

        txtPermissao = linhaDiagnostico();
        txtChave = linhaDiagnostico();
        txtPortaAtual = linhaDiagnostico();
        raiz.addView(txtPermissao);
        raiz.addView(txtChave);
        raiz.addView(txtPortaAtual);

        raiz.addView(criarDivisor());

        btnVerificar = criarBotao("Verificar / Ativar Porta 5555");
        btnVerificar.setOnClickListener(v -> executarEmFundo(false, true));
        raiz.addView(btnVerificar, margensInferiores(dp(8)));

        btnTestarTls = criarBotao("Testar Reativação via Depuração sem fios (TLS -> 5555)");
        btnTestarTls.setOnClickListener(v -> executarEmFundo(true, false));
        raiz.addView(btnTestarTls);

        TextView detalhe = new TextView(this);
        detalhe.setText("ADB :5555 · v1.0.0");
        detalhe.setTextColor(COR_SECUNDARIO);
        detalhe.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        detalhe.setGravity(Gravity.END);
        detalhe.setPadding(0, dp(20), 0, 0);
        raiz.addView(detalhe);

        scroll.addView(raiz);
        setContentView(scroll);
        btnVerificar.requestFocus();
    }

    private View criarDivisor() {
        View div = new View(this);
        div.setBackgroundColor(COR_LINHA_SUAVE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(18);
        lp.bottomMargin = dp(18);
        div.setLayoutParams(lp);
        return div;
    }

    private TextView linhaDiagnostico() {
        TextView tv = new TextView(this);
        tv.setTextColor(COR_GELO);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(0, dp(3), 0, dp(3));
        return tv;
    }

    private Button criarBotao(String texto) {
        Button b = new Button(this);
        b.setText(texto);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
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
            GradientDrawable fundo = new GradientDrawable();
            fundo.setColor(COR_FOCO_FUNDO);

            GradientDrawable barraEsquerda = new GradientDrawable();
            barraEsquerda.setColor(COR_TURQUESA);

            GradientDrawable barraInferior = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{COR_ROXO, COR_COBALTO, COR_MAGENTA, COR_CORAL});

            LayerDrawable ld = new LayerDrawable(new Drawable[]{fundo, barraEsquerda, barraInferior});
            ld.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL);
            ld.setLayerWidth(1, dp(4));
            ld.setLayerGravity(2, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
            ld.setLayerHeight(2, dp(2));

            b.setBackground(ld);
            b.setTextColor(COR_BRANCO);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            GradientDrawable fundo = new GradientDrawable();
            fundo.setColor(Color.TRANSPARENT);

            GradientDrawable linha = new GradientDrawable();
            linha.setColor(COR_LINHA_SUAVE);

            LayerDrawable ld = new LayerDrawable(new Drawable[]{fundo, linha});
            ld.setLayerGravity(1, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
            ld.setLayerHeight(1, dp(1));

            b.setBackground(ld);
            b.setTextColor(COR_GELO);
            b.setTypeface(Typeface.DEFAULT);
        }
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
