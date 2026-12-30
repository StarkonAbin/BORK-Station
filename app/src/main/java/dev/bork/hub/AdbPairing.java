package dev.bork.hub;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLSocket;

/** Pairs BORK with this phone's Wireless debugging, the same way "adb pair" does from a computer. */
final class AdbPairing {
    static final class WrongCode extends IOException {
        WrongCode() { super("Wrong pairing code"); }
    }

    private static final byte[] CLIENT = "adb pair client\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SERVER = "adb pair server\0".getBytes(StandardCharsets.US_ASCII);
    private static final int PEER_INFO_SIZE = 8192;

    private AdbPairing() {}

    static void pair(int port, String code, AdbKey key) throws Exception {
        try (Socket plain = new Socket()) {
            plain.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            plain.setSoTimeout(10000);
            plain.setTcpNoDelay(true);
            SSLSocket tls = key.secure(plain);
            byte[] digits = code.getBytes(StandardCharsets.US_ASCII);
            byte[] password = ByteBuffer.allocate(digits.length + 64).put(digits).put(exported(tls)).array();
            Spake2 spake = new Spake2(true, CLIENT, SERVER, password);
            DataInputStream in = new DataInputStream(tls.getInputStream());
            DataOutputStream out = new DataOutputStream(tls.getOutputStream());

            send(out, 0, spake.message());
            byte[] secret = sessionKey(spake.finish(receive(in, 0)));

            byte[] info = new byte[PEER_INFO_SIZE];
            byte[] mine = key.adbPublicKey();
            System.arraycopy(mine, 0, info, 1, mine.length);
            send(out, 1, crypt(Cipher.ENCRYPT_MODE, secret, info));
            byte[] reply;
            try {
                reply = receive(in, 1);
            } catch (IOException e) {
                throw new WrongCode();
            }
            try {
                crypt(Cipher.DECRYPT_MODE, secret, reply);
            } catch (AEADBadTagException e) {
                throw new WrongCode();
            }
        }
    }

    /** Ties the code to this TLS connection, so nobody can sit in the middle. */
    private static byte[] exported(SSLSocket s) throws Exception {
        String label = "adb-label\0";
        Exception last = null;
        for (String owner : new String[] {"android.net.ssl.SSLSockets", "com.android.org.conscrypt.Conscrypt"}) {
            try {
                return (byte[]) Class.forName(owner)
                        .getMethod("exportKeyingMaterial", SSLSocket.class, String.class, byte[].class, int.class)
                        .invoke(null, s, label, null, 64);
            } catch (ReflectiveOperationException e) {
                last = e;
            }
        }
        throw new UnsupportedOperationException("This Android version doesn't offer what pairing needs", last);
    }

    static byte[] sessionKey(byte[] shared) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] extracted = mac.doFinal(shared);
        mac.init(new SecretKeySpec(extracted, "HmacSHA256"));
        mac.update("adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII));
        return java.util.Arrays.copyOf(mac.doFinal(new byte[] {1}), 16);
    }

    /** Each side sends one message, so the counter that makes up the nonce is always zero. */
    static byte[] crypt(int mode, byte[] key, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, new byte[12]));
        return c.doFinal(data);
    }

    private static void send(DataOutputStream out, int type, byte[] body) throws IOException {
        out.write(ByteBuffer.allocate(6 + body.length).order(ByteOrder.BIG_ENDIAN)
                .put((byte) 1).put((byte) type).putInt(body.length).put(body).array());
        out.flush();
    }

    private static byte[] receive(DataInputStream in, int type) throws IOException {
        int version = in.readUnsignedByte(), got = in.readUnsignedByte(), size = in.readInt();
        if (version != 1 || got != type || size <= 0 || size > 2 * PEER_INFO_SIZE) {
            throw new IOException("Unexpected pairing reply");
        }
        byte[] body = new byte[size];
        in.readFully(body);
        return body;
    }
}
