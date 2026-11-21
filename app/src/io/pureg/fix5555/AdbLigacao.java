package io.pureg.fix5555;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Cliente ADB mínimo, sem dependências do Android, para falar com o adbd do próprio dispositivo.
 *
 * Suporta os dois modos do adbd:
 * - clássico (porta 5555): autenticação RSA por assinatura; uma chave nova provoca o pedido
 *   «Permitir a depuração?» no ecrã;
 * - Depuração sem fios (Android 11+): o adbd responde com STLS e a ligação passa a TLS 1.3,
 *   autenticada pelo certificado do cliente (a chave tem de estar autorizada).
 *
 * Protocolo: https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/protocol.txt
 */
final class AdbLigacao implements Closeable {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            CLSE = 0x45534c43, WRTE = 0x45545257, STLS = 0x534c5453;
    private static final int VERSAO = 0x01000001, VERSAO_STLS = 0x01000000, MAX_DADOS = 256 * 1024;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    /** Início do bloco PKCS#1 de uma assinatura SHA-1 (o adbd trata o token como se fosse o resumo). */
    private static final byte[] PREFIXO_SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** A chave da app ainda não está autorizada no dispositivo. */
    static final class ChaveNaoAutorizada extends IOException {
        ChaveNaoAutorizada(String mensagem) { super(mensagem); }
    }

    /** Avisado quando o dispositivo está a mostrar o pedido de autorização no ecrã. */
    interface Aprovacao { void aEsperar(); }

    /** Par de chaves RSA e o certificado autoassinado usado no TLS. */
    static final class Chaves {
        final PrivateKey privada;
        final PublicKey publica;
        final X509Certificate certificado;
        final String nome;

        Chaves(PrivateKey privada, PublicKey publica, X509Certificate certificado, String nome) {
            this.privada = privada;
            this.publica = publica;
            this.certificado = certificado;
            this.nome = nome;
        }
    }

    private static final class Mensagem {
        int comando, arg0, arg1;
        byte[] dados;
    }

    private Socket socket;
    private DataInputStream entrada;
    private OutputStream saida;
    private boolean tls;
    private int proximoId = 1;

    private AdbLigacao(Socket socket) throws IOException {
        usar(socket);
    }

    private void usar(Socket s) throws IOException {
        socket = s;
        entrada = new DataInputStream(s.getInputStream());
        saida = s.getOutputStream();
    }

    /** Indica se a ligação passou a TLS (Depuração sem fios). */
    boolean usaTls() { return tls; }

    /**
     * Liga e autentica. Com {@code esperaAprovacaoMs > 0}, se o dispositivo não conhecer a chave, envia-a e espera que
     * o pedido seja aceite no ecrã; com 0, falha logo com {@link ChaveNaoAutorizada}.
     */
    static AdbLigacao ligar(Chaves chaves, String anfitriao, int porta, int esperaAprovacaoMs, Aprovacao aprovacao)
            throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(anfitriao, porta), 3000);
            s.setSoTimeout(10_000);
        } catch (IOException e) {
            fecharSilenciosamente(s);
            throw new IOException("Não foi possível ligar a " + anfitriao + ":" + porta + " (" + e.getMessage() + ")");
        }
        AdbLigacao adb = new AdbLigacao(s);
        try {
            adb.enviar(CNXN, VERSAO, MAX_DADOS, "host::\0".getBytes(StandardCharsets.US_ASCII));
            boolean assinou = false, ofereceuChave = false;
            while (true) {
                Mensagem m;
                try {
                    m = adb.ler();
                } catch (EOFException | SocketTimeoutException e) {
                    if (ofereceuChave) throw new ChaveNaoAutorizada("O pedido de autorização não foi aceite no ecrã.");
                    if (assinou) throw new ChaveNaoAutorizada("O dispositivo não conhece a chave da app.");
                    throw new IOException("O ADB do dispositivo não respondeu.");
                } catch (javax.net.ssl.SSLException e) {
                    // O adbd fecha o TLS com um alerta (CERTIFICATE_UNKNOWN) quando não conhece a chave.
                    throw new ChaveNaoAutorizada("A Depuração sem fios recusou a chave da app (" + e.getMessage() + ").");
                }
                if (m.comando == CNXN) {
                    adb.socket.setSoTimeout(20_000);
                    return adb;
                }
                if (m.comando == STLS) {
                    if (adb.tls) throw new IOException("Pedido STLS repetido.");
                    adb.iniciarTls(chaves, anfitriao, porta);
                    continue;
                }
                if (m.comando != AUTH || m.arg0 != AUTH_TOKEN) throw new IOException("Resposta inesperada do ADB.");
                if (!assinou) {
                    adb.enviar(AUTH, AUTH_SIGNATURE, 0, assinar(chaves.privada, m.dados));
                    assinou = true;
                } else if (!ofereceuChave && esperaAprovacaoMs > 0) {
                    // Chave desconhecida: envia a pública; o ecrã mostra «Permitir a depuração?».
                    adb.enviar(AUTH, AUTH_RSAPUBLICKEY, 0, chavePublicaAdb(chaves.publica, chaves.nome));
                    ofereceuChave = true;
                    if (aprovacao != null) aprovacao.aEsperar();
                    adb.socket.setSoTimeout(esperaAprovacaoMs);
                } else if (ofereceuChave) {
                    throw new ChaveNaoAutorizada("O dispositivo recusou a chave da app.");
                } else {
                    throw new ChaveNaoAutorizada("O dispositivo não conhece a chave da app.");
                }
            }
        } catch (IOException | RuntimeException e) {
            adb.close();
            throw e;
        }
    }

    /** Responde ao STLS e passa a ligação a TLS 1.3, apresentando o certificado da chave da app. */
    private void iniciarTls(Chaves chaves, String anfitriao, int porta) throws IOException {
        enviar(STLS, VERSAO_STLS, 0, null);
        try {
            SSLContext contexto = SSLContext.getInstance("TLS");
            contexto.init(new KeyManager[]{new GestorChave(chaves)}, new TrustManager[]{new AceitarServidor()}, null);
            SSLSocket ssl = (SSLSocket) contexto.getSocketFactory().createSocket(socket, anfitriao, porta, true);
            ssl.setUseClientMode(true);
            ssl.setEnabledProtocols(new String[]{"TLSv1.3"});
            ssl.setSoTimeout(10_000);
            ssl.startHandshake();
            usar(ssl);
            tls = true;
        } catch (GeneralSecurityException e) {
            throw new IOException("TLS indisponível: " + e.getMessage(), e);
        } catch (javax.net.ssl.SSLException e) {
            throw new ChaveNaoAutorizada("A Depuração sem fios recusou a ligação TLS (" + e.getMessage() + ").");
        }
    }

    /**
     * Abre um serviço do adbd (por exemplo {@code tcpip:5555} ou {@code shell:echo ok}) e devolve o que ele escrever.
     * Termina quando o adbd fecha o canal ou a ligação (o {@code tcpip} reinicia o adbd logo a seguir).
     */
    String servico(String nome) throws IOException {
        int local = proximoId++;
        enviar(OPEN, local, 0, (nome + "\0").getBytes(StandardCharsets.UTF_8));
        int remoto = 0;
        ByteArrayOutputStream resultado = new ByteArrayOutputStream();
        while (true) {
            Mensagem m;
            try {
                m = ler();
            } catch (IOException e) {
                if (remoto != 0) return resultado.toString("UTF-8");  // o adbd reiniciou depois de aceitar
                throw e;
            }
            if (m.arg1 != local) continue;
            if (m.comando == OKAY) {
                remoto = m.arg0;
            } else if (m.comando == WRTE) {
                resultado.write(m.dados);
                enviar(OKAY, local, m.arg0, null);
            } else if (m.comando == CLSE) {
                if (remoto == 0 && m.arg0 == 0) throw new IOException("O ADB recusou o serviço " + nome + ".");
                try { enviar(CLSE, local, m.arg0, null); } catch (IOException ignorada) {}
                return resultado.toString("UTF-8");
            }
        }
    }

    @Override public void close() {
        fecharSilenciosamente(socket);
    }

    private static void fecharSilenciosamente(Socket s) {
        try { if (s != null) s.close(); } catch (IOException ignorada) {}
    }

    private Mensagem ler() throws IOException {
        byte[] cabecalho = new byte[24];
        entrada.readFully(cabecalho);
        ByteBuffer b = ByteBuffer.wrap(cabecalho).order(ByteOrder.LITTLE_ENDIAN);
        Mensagem m = new Mensagem();
        m.comando = b.getInt();
        m.arg0 = b.getInt();
        m.arg1 = b.getInt();
        int tamanho = b.getInt();
        b.getInt();  // soma de verificação (o adbd recente não a confirma)
        int magia = b.getInt();
        if ((m.comando ^ 0xffffffff) != magia) throw new IOException("Mensagem ADB inválida.");
        if (tamanho < 0 || tamanho > 1024 * 1024) throw new IOException("Mensagem ADB demasiado grande.");
        m.dados = new byte[tamanho];
        entrada.readFully(m.dados);
        return m;
    }

    private void enviar(int comando, int arg0, int arg1, byte[] dados) throws IOException {
        int tamanho = dados == null ? 0 : dados.length;
        int soma = 0;
        if (dados != null) for (byte x : dados) soma += x & 0xff;
        ByteBuffer b = ByteBuffer.allocate(24 + tamanho).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(comando).putInt(arg0).putInt(arg1).putInt(tamanho).putInt(soma).putInt(comando ^ 0xffffffff);
        if (dados != null) b.put(dados);
        saida.write(b.array());
        saida.flush();
    }

    /** Assina o token do adbd: PKCS#1 v1.5 com o prefixo SHA-1, tal como o cliente adb oficial. */
    static byte[] assinar(PrivateKey chave, byte[] token) throws IOException {
        try {
            byte[] bloco = new byte[256];
            bloco[1] = 1;
            int separador = bloco.length - PREFIXO_SHA1.length - token.length - 1;
            for (int i = 2; i < separador; i++) bloco[i] = (byte) 0xff;
            System.arraycopy(PREFIXO_SHA1, 0, bloco, separador + 1, PREFIXO_SHA1.length);
            System.arraycopy(token, 0, bloco, separador + 1 + PREFIXO_SHA1.length, token.length);
            Cipher cifra = Cipher.getInstance("RSA/ECB/NoPadding");
            cifra.init(Cipher.ENCRYPT_MODE, chave);
            return cifra.doFinal(bloco);
        } catch (GeneralSecurityException e) {
            throw new IOException("Assinatura ADB: " + e.getMessage());
        }
    }

    /** Chave pública no formato do adbd (estrutura RSAPublicKey em base64, seguida de um nome). */
    static byte[] chavePublicaAdb(PublicKey chave, String nome) {
        RSAPublicKey rsa = (RSAPublicKey) chave;
        BigInteger n = rsa.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n0inv.intValue());
        b.put(littleEndian(n, 256));
        b.put(littleEndian(rr, 256));
        b.putInt(rsa.getPublicExponent().intValue());
        String texto = Base64.getEncoder().encodeToString(b.array()) + " " + nome + "\0";
        return texto.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] littleEndian(BigInteger valor, int tamanho) {
        byte[] big = valor.toByteArray();
        byte[] little = new byte[tamanho];
        for (int i = 0; i < tamanho && i < big.length; i++) little[i] = big[big.length - 1 - i];
        return little;
    }

    /** Apresenta sempre o certificado da app (o adbd envia nomes de AC derivados das chaves que conhece). */
    private static final class GestorChave implements X509KeyManager {
        private static final String ALIAS = "adb";
        private final Chaves chaves;

        GestorChave(Chaves chaves) { this.chaves = chaves; }

        @Override public String chooseClientAlias(String[] tipos, Principal[] emissores, Socket s) { return ALIAS; }
        @Override public String[] getClientAliases(String tipo, Principal[] emissores) { return new String[]{ALIAS}; }
        @Override public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{chaves.certificado}; }
        @Override public PrivateKey getPrivateKey(String alias) { return chaves.privada; }
        @Override public String chooseServerAlias(String tipo, Principal[] emissores, Socket s) { return null; }
        @Override public String[] getServerAliases(String tipo, Principal[] emissores) { return null; }
    }

    /**
     * O certificado do adbd é autoassinado e gerado no próprio dispositivo; a ligação é sempre local (127.0.0.1),
     * por isso não há cadeia a validar. A segurança vem do lado do adbd, que só aceita chaves autorizadas.
     */
    private static final class AceitarServidor implements X509TrustManager {
        @Override public void checkClientTrusted(X509Certificate[] cadeia, String tipo) {}
        @Override public void checkServerTrusted(X509Certificate[] cadeia, String tipo) {}
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
