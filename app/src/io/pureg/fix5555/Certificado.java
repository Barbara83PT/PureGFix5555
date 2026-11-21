package io.pureg.fix5555;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Gera um certificado X.509 autoassinado para a chave RSA da app, codificado à mão em DER (o Android não tem API
 * pública para isto). O adbd só olha para a chave pública do certificado; o resto apenas tem de ser válido.
 */
final class Certificado {
    private Certificado() {}

    /** sha256WithRSAEncryption (1.2.840.113549.1.1.11) */
    private static final byte[] OID_SHA256_RSA = {0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b};
    /** commonName (2.5.4.3) */
    private static final byte[] OID_CN = {0x06, 0x03, 0x55, 0x04, 0x03};
    private static final byte[] NULO = {0x05, 0x00};

    static X509Certificate autoassinado(KeyPair par, String nome) throws GeneralSecurityException {
        byte[] algoritmo = sequencia(OID_SHA256_RSA, NULO);
        byte[] nomeDer = sequencia(conjunto(sequencia(OID_CN, tlv(0x0c, nome.getBytes(StandardCharsets.UTF_8)))));
        byte[] validade = sequencia(
                utcTime(new Date(System.currentTimeMillis() - 24L * 3600 * 1000)),
                tlv(0x17, "491231235959Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] tbs = sequencia(
                tlv(0xa0, inteiro(BigInteger.valueOf(2))),                       // versão 3
                inteiro(new BigInteger(62, new SecureRandom()).add(BigInteger.ONE)),
                algoritmo,
                nomeDer,
                validade,
                nomeDer,
                par.getPublic().getEncoded());                                  // SubjectPublicKeyInfo
        Signature assinatura = Signature.getInstance("SHA256withRSA");
        assinatura.initSign(par.getPrivate());
        assinatura.update(tbs);
        byte[] valor = assinatura.sign();
        byte[] bits = new byte[valor.length + 1];
        System.arraycopy(valor, 0, bits, 1, valor.length);
        byte[] der = sequencia(tbs, algoritmo, tlv(0x03, bits));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    private static byte[] utcTime(Date data) {
        SimpleDateFormat f = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(0x17, f.format(data).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] inteiro(BigInteger v) { return tlv(0x02, v.toByteArray()); }

    private static byte[] sequencia(byte[]... partes) { return tlv(0x30, juntar(partes)); }

    private static byte[] conjunto(byte[]... partes) { return tlv(0x31, juntar(partes)); }

    private static byte[] juntar(byte[]... partes) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : partes) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    private static byte[] tlv(int etiqueta, byte[] conteudo) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(etiqueta);
        int n = conteudo.length;
        if (n < 0x80) {
            o.write(n);
        } else {
            int bytes = n > 0xffffff ? 4 : n > 0xffff ? 3 : n > 0xff ? 2 : 1;
            o.write(0x80 | bytes);
            for (int i = bytes - 1; i >= 0; i--) o.write((n >>> (8 * i)) & 0xff);
        }
        o.write(conteudo, 0, n);
        return o.toByteArray();
    }
}
