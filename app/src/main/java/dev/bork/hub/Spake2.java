package dev.bork.hub;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The password exchange adb pairing uses: SPAKE2 over edwards25519, matching BoringSSL's
 * implementation byte for byte. It proves both sides know the pairing code without revealing it.
 */
final class Spake2 {
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger ORDER = BigInteger.ONE.shiftLeft(252)
            .add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger D = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger SQRT_M1 = BigInteger.valueOf(2).modPow(P.shiftRight(2), P);
    private static final Point BASE = decode(hex("5866666666666666666666666666666666666666666666666666666666666666"));
    static final Point M = decode(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"));
    static final Point N = decode(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"));

    private final boolean client;
    private final byte[] clientName, serverName, passwordHash, message;
    private final BigInteger secret, passwordScalar;

    Spake2(boolean client, byte[] clientName, byte[] serverName, byte[] password) throws GeneralSecurityException {
        this.client = client;
        this.clientName = clientName;
        this.serverName = serverName;
        byte[] random = new byte[64];
        new SecureRandom().nextBytes(random);
        secret = little(random).mod(ORDER).shiftLeft(3);
        passwordHash = MessageDigest.getInstance("SHA-512").digest(password);
        // BoringSSL makes the scalar a multiple of eight by adding multiples of the group order.
        BigInteger w = little(passwordHash).mod(ORDER);
        for (int bit = 0; bit < 3; bit++) if (w.testBit(bit)) w = w.add(ORDER.shiftLeft(bit));
        passwordScalar = w;
        message = BASE.times(secret).plus((client ? M : N).times(passwordScalar)).encode();
    }

    byte[] message() { return message.clone(); }

    /** The shared 64-byte key. Both sides get the same one only if they used the same password. */
    byte[] finish(byte[] theirs) throws GeneralSecurityException {
        Point q = decode(theirs);
        if (q == null) throw new GeneralSecurityException("Bad pairing message");
        Point shared = q.plus((client ? N : M).times(passwordScalar).negate()).times(secret);
        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        for (byte[] part : new byte[][] {clientName, serverName, client ? message : theirs,
                client ? theirs : message, shared.encode(), passwordHash}) {
            sha.update(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(part.length).array());
            sha.update(part);
        }
        return sha.digest();
    }

    static final class Point {
        final BigInteger x, y, z, t;

        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.t = t;
        }

        Point plus(Point o) {
            BigInteger a = y.subtract(x).multiply(o.y.subtract(o.x)).mod(P);
            BigInteger b = y.add(x).multiply(o.y.add(o.x)).mod(P);
            BigInteger c = t.multiply(o.t).mod(P).multiply(D).shiftLeft(1).mod(P);
            BigInteger d = z.multiply(o.z).shiftLeft(1).mod(P);
            BigInteger e = b.subtract(a), f = d.subtract(c), g = d.add(c), h = b.add(a);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P));
        }

        Point negate() { return new Point(P.subtract(x).mod(P), y, z, P.subtract(t).mod(P)); }

        Point times(BigInteger k) {
            Point r = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);
            for (int i = k.bitLength() - 1; i >= 0; i--) {
                r = r.plus(r);
                if (k.testBit(i)) r = r.plus(this);
            }
            return r;
        }

        byte[] encode() {
            BigInteger inverse = z.modInverse(P), ax = x.multiply(inverse).mod(P), ay = y.multiply(inverse).mod(P);
            byte[] big = ay.toByteArray(), out = new byte[32];
            for (int i = 0; i < big.length && i < 32; i++) out[i] = big[big.length - 1 - i];
            if (ax.testBit(0)) out[31] |= (byte) 0x80;
            return out;
        }
    }

    static Point decode(byte[] in) {
        if (in.length != 32) return null;
        byte[] b = in.clone();
        boolean odd = (b[31] & 0x80) != 0;
        b[31] &= 0x7f;
        BigInteger y = little(b);
        if (y.compareTo(P) >= 0) return null;
        BigInteger y2 = y.multiply(y).mod(P);
        BigInteger x2 = y2.subtract(BigInteger.ONE).multiply(D.multiply(y2).add(BigInteger.ONE).modInverse(P)).mod(P);
        BigInteger x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (!x.multiply(x).mod(P).equals(x2)) x = x.multiply(SQRT_M1).mod(P);
        if (!x.multiply(x).mod(P).equals(x2)) return null;
        if (x.testBit(0) != odd) x = P.subtract(x).mod(P);
        return new Point(x, y, BigInteger.ONE, x.multiply(y).mod(P));
    }

    private static BigInteger little(byte[] b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i];
        return new BigInteger(1, r);
    }

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
