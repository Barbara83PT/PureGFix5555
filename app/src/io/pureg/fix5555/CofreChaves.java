package io.pureg.fix5555;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Gere o par de chaves RSA-2048 privado da aplicação em armazenamento privado ({@code getFilesDir()}).
 * Pode gerar uma chave própria ou importar a chave {@code adbkey} em PEM já emparelhada do computador.
 */
final class CofreChaves {
    private static final String FICHEIRO_PRIVADA = "adbkey";
    private static final String FICHEIRO_PUBLICA = "adbkey.pub";
    private static final String FICHEIRO_ORIGEM = "adbkey.origem";
    private static final String NOME_CHAVE = "PureGFix5555@tv";

    private CofreChaves() {}

    static synchronized AdbLigacao.Chaves obter(Context c) throws IOException {
        File dir = c.getFilesDir();
        File fPriv = new File(dir, FICHEIRO_PRIVADA);
        File fPub = new File(dir, FICHEIRO_PUBLICA);
        File fOrigem = new File(dir, FICHEIRO_ORIGEM);
        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            KeyPair par = null;
            if (fPriv.isFile() && fPub.isFile()) {
                try {
                    PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(lerFicheiro(fPriv)));
                    PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(lerFicheiro(fPub)));
                    par = new KeyPair(pub, priv);
                } catch (GeneralSecurityException | IOException ignored) {
                    par = null;
                }
            }
            if (par == null) {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                par = gen.generateKeyPair();
                escreverAtomico(fPriv, par.getPrivate().getEncoded());
                escreverAtomico(fPub, par.getPublic().getEncoded());
                escreverAtomico(fOrigem, "gerada".getBytes(StandardCharsets.UTF_8));
            } else if (!fOrigem.isFile()) {
                escreverAtomico(fOrigem, "gerada".getBytes(StandardCharsets.UTF_8));
            }
            X509Certificate cert = Certificado.autoassinado(par, NOME_CHAVE);
            return new AdbLigacao.Chaves(par.getPrivate(), par.getPublic(), cert, NOME_CHAVE);
        } catch (GeneralSecurityException e) {
            throw new IOException("Erro ao preparar a chave ADB: " + e.getMessage(), e);
        }
    }

    /**
     * Importa uma chave privada RSA no formato PKCS#8 PEM ({@code -----BEGIN PRIVATE KEY-----}),
     * extrai a chave pública correspondente e guarda ambas no armazenamento privado da app.
     */
    static synchronized void importarPem(Context c, byte[] pemBytes) throws IOException {
        if (pemBytes == null || pemBytes.length == 0) {
            throw new IOException("Ficheiro PEM vazio.");
        }
        String texto = new String(pemBytes, StandardCharsets.UTF_8);
        StringBuilder b64 = new StringBuilder();
        for (String linha : texto.split("\\r?\\n")) {
            String l = linha.trim();
            if (l.isEmpty() || l.startsWith("-----")) continue;
            b64.append(l);
        }
        if (b64.length() == 0) {
            throw new IOException("Conteúdo PEM inválido.");
        }
        byte[] der;
        try {
            der = Base64.getMimeDecoder().decode(b64.toString());
        } catch (IllegalArgumentException e) {
            throw new IOException("Base64 inválido no ficheiro PEM.", e);
        }
        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(der));
            if (!(priv instanceof RSAPrivateCrtKey)) {
                throw new IOException("A chave privada importada não contém parâmetros RSA CRT.");
            }
            RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
            PublicKey pub = kf.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
            File dir = c.getFilesDir();
            escreverAtomico(new File(dir, FICHEIRO_PRIVADA), priv.getEncoded());
            escreverAtomico(new File(dir, FICHEIRO_PUBLICA), pub.getEncoded());
            escreverAtomico(new File(dir, FICHEIRO_ORIGEM), "importada".getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IOException("Chave privada RSA inválida: " + e.getMessage(), e);
        }
    }

    static synchronized boolean existe(Context c) {
        File dir = c.getFilesDir();
        return new File(dir, FICHEIRO_PRIVADA).isFile() && new File(dir, FICHEIRO_PUBLICA).isFile();
    }

    static synchronized String origem(Context c) {
        File dir = c.getFilesDir();
        File fOrigem = new File(dir, FICHEIRO_ORIGEM);
        if (fOrigem.isFile()) {
            try {
                String v = new String(lerFicheiro(fOrigem), StandardCharsets.UTF_8).trim();
                if ("importada".equals(v) || "gerada".equals(v)) return v;
            } catch (IOException ignored) {}
        }
        return existe(c) ? "gerada" : "nenhuma";
    }

    static synchronized String impressaoCurta(Context c) {
        File fPub = new File(c.getFilesDir(), FICHEIRO_PUBLICA);
        if (!fPub.isFile()) return "-";
        try {
            byte[] pub = lerFicheiro(fPub);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(pub);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8 && i < hash.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format("%02X", hash[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "-";
        }
    }

    static synchronized void apagar(Context c) {
        File dir = c.getFilesDir();
        new File(dir, FICHEIRO_PRIVADA).delete();
        new File(dir, FICHEIRO_PUBLICA).delete();
        new File(dir, FICHEIRO_ORIGEM).delete();
    }

    private static byte[] lerFicheiro(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void escreverAtomico(File destino, byte[] dados) throws IOException {
        File tmp = new File(destino.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(dados);
            out.getFD().sync();
        }
        if (!tmp.renameTo(destino)) {
            tmp.delete();
            throw new IOException("Não foi possível gravar " + destino.getName());
        }
    }
}
