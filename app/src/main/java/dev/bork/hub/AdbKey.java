package dev.bork.hub;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/** BORK's own adb identity, kept in the app's private storage: an RSA key and a certificate for it. */
final class AdbKey {
    private final RSAPrivateCrtKey key;
    private final X509Certificate certificate;

    AdbKey(File file) throws Exception {
        if (!file.exists()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            Files.write(file.toPath(), g.generateKeyPair().getPrivate().getEncoded());
        }
        key = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(file.toPath())));
        certificate = selfSigned();
    }

    /** The public key in adb's own format, as stored in the phone's list of paired devices. */
    byte[] adbPublicKey() {
        BigInteger n = key.getModulus(), word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(word.subtract(n.mod(word).modInverse(word)).intValue());
        b.put(little(n));
        b.put(little(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(key.getPublicExponent().intValue());
        return (Base64.getEncoder().encodeToString(b.array()) + " BORK\0").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] little(BigInteger v) {
        byte[] big = v.toByteArray(), out = new byte[256];
        for (int i = 0; i < 256 && i < big.length; i++) out[i] = big[big.length - 1 - i];
        return out;
    }

    /** adb checks the key in the certificate, not who signed it. */
    private X509Certificate selfSigned() throws Exception {
        byte[] algorithm = der(0x30, Spake2.hex("06092a864886f70d01010b0500"));
        byte[] name = der(0x30, der(0x31, der(0x30, Spake2.hex("0603550403"),
                der(0x0c, "BORK".getBytes(StandardCharsets.US_ASCII)))));
        byte[] validity = der(0x30, der(0x17, "200101000000Z".getBytes(StandardCharsets.US_ASCII)),
                der(0x17, "490101000000Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] rsa = der(0x30, der(0x02, key.getModulus().toByteArray()),
                der(0x02, key.getPublicExponent().toByteArray()));
        byte[] publicKey = der(0x30, der(0x30, Spake2.hex("06092a864886f70d0101010500")),
                der(0x03, new byte[] {0}, rsa));
        byte[] body = der(0x30, der(0xa0, Spake2.hex("020102")), Spake2.hex("020101"), algorithm, name, validity,
                name, publicKey);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(key);
        s.update(body);
        byte[] all = der(0x30, body, algorithm, der(0x03, new byte[] {0}, s.sign()));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(all));
    }

    private static byte[] der(int tag, byte[]... parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream(), out = new ByteArrayOutputStream();
        for (byte[] p : parts) body.write(p, 0, p.length);
        int n = body.size();
        out.write(tag);
        if (n >= 256) {
            out.write(0x82);
            out.write(n >> 8);
        } else if (n >= 128) {
            out.write(0x81);
        }
        out.write(n);
        out.write(body.toByteArray(), 0, n);
        return out.toByteArray();
    }

    /** TLS over an open connection to this phone's own adb. */
    SSLSocket secure(Socket plain) throws Exception {
        SSLContext c = SSLContext.getInstance("TLSv1.3");
        c.init(new X509ExtendedKeyManager[] {new X509ExtendedKeyManager() {
            @Override public String chooseClientAlias(String[] t, Principal[] i, Socket s) { return "bork"; }
            @Override public X509Certificate[] getCertificateChain(String a) { return new X509Certificate[] {certificate}; }
            @Override public PrivateKey getPrivateKey(String a) { return key; }
            @Override public String[] getClientAliases(String t, Principal[] i) { return new String[] {"bork"}; }
            @Override public String[] getServerAliases(String t, Principal[] i) { return null; }
            @Override public String chooseServerAlias(String t, Principal[] i, Socket s) { return null; }
        }}, new TrustManager[] {new X509TrustManager() {
            // adb's certificate is made up on the phone, so there is no authority to check. Only used on
            // 127.0.0.1. While pairing, the code itself proves who is on the other side.
            @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
            @Override public void checkServerTrusted(X509Certificate[] c, String a) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, new SecureRandom());
        SSLSocket s = (SSLSocket) c.getSocketFactory().createSocket(plain, "127.0.0.1", plain.getPort(), true);
        s.setEnabledProtocols(new String[] {"TLSv1.3"});
        s.setUseClientMode(true);
        s.startHandshake();
        return s;
    }
}
