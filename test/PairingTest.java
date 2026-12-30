package dev.bork.hub;

import java.io.File;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;

public final class PairingTest {
    static void check(String what, boolean ok) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }

    /** BoringSSL's published recipe for the two fixed points. */
    static byte[] derive(String seed) throws Exception {
        byte[] v = seed.getBytes("US-ASCII");
        do v = MessageDigest.getInstance("SHA-256").digest(v); while (Spake2.decode(v) == null);
        return v;
    }

    public static void main(String[] a) throws Exception {
        check("point M matches its recipe", Arrays.equals(derive("edwards25519 point generation seed (M)"), Spake2.M.encode()));
        check("point N matches its recipe", Arrays.equals(derive("edwards25519 point generation seed (N)"), Spake2.N.encode()));
        byte[] c = "adb pair client\0".getBytes(), s = "adb pair server\0".getBytes();
        for (int i = 0; i < 8; i++) {
            Spake2 x = new Spake2(true, c, s, ("12345" + i).getBytes()), y = new Spake2(false, c, s, ("12345" + i).getBytes());
            byte[] kx = x.finish(y.message()), ky = y.finish(x.message());
            if (!Arrays.equals(kx, ky)) throw new AssertionError("keys differ");
            byte[] box = AdbPairing.crypt(Cipher.ENCRYPT_MODE, AdbPairing.sessionKey(kx), new byte[8192]);
            if (box.length != 8208 || AdbPairing.crypt(Cipher.DECRYPT_MODE, AdbPairing.sessionKey(ky), box).length != 8192) throw new AssertionError("box");
        }
        System.out.println("ok  same code gives the same key");
        Spake2 x = new Spake2(true, c, s, "111111".getBytes()), y = new Spake2(false, c, s, "111112".getBytes());
        check("different code gives a different key", !Arrays.equals(x.finish(y.message()), y.finish(x.message())));
        File f = new File(a[0], "key");
        AdbKey k = new AdbKey(f);
        byte[] pub = k.adbPublicKey();
        check("same key after reload", Arrays.equals(pub, new AdbKey(f).adbPublicKey()));
        java.nio.file.Files.write(new File(a[0], "key.pub").toPath(), pub);
        java.nio.file.Files.write(new File(a[0], "key.der").toPath(), java.nio.file.Files.readAllBytes(f.toPath()));
    }
}
