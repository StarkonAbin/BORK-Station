package dev.bork.hub;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLSocket;

/** A minimal adb client for this phone's Wireless debugging. Runs one shell command at a time. */
final class AdbShell implements AutoCloseable {
    static final class NotPaired extends IOException {
        NotPaired(Throwable cause) { super("BORK is not paired", cause); }
    }

    private static final int CNXN = command("CNXN"), STLS = command("STLS"), OPEN = command("OPEN"),
            OKAY = command("OKAY"), WRTE = command("WRTE"), CLSE = command("CLSE");
    private static final int VERSION = 0x01000001, MAX_DATA = 4096;

    private final Socket plain = new Socket();
    private DataInputStream in;
    private OutputStream out;
    private int nextId = 1;
    private int command, arg0, arg1;
    private byte[] data;

    AdbShell(int port, AdbKey key) throws Exception {
        try {
            plain.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            plain.setSoTimeout(10000);
            in = new DataInputStream(plain.getInputStream());
            out = plain.getOutputStream();
            send(CNXN, VERSION, MAX_DATA, "host::\0");
            receive();
            if (command != STLS) throw new IOException("adb did not offer an encrypted connection");
            send(STLS, 0x01000000, 0, "");
            try {
                SSLSocket tls = key.secure(plain);
                in = new DataInputStream(tls.getInputStream());
                out = tls.getOutputStream();
                receive();
            } catch (IOException e) {
                // adb simply hangs up on a key it doesn't know.
                throw new NotPaired(e);
            }
            if (command != CNXN) throw new IOException("adb did not accept the connection");
        } catch (Exception e) {
            close();
            throw e;
        }
    }

    String run(String line) throws IOException {
        int id = nextId++;
        send(OPEN, id, 0, "shell:" + line + "\0");
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        while (true) {
            receive();
            if (arg1 != id) continue;
            if (command == WRTE) {
                text.write(data);
                send(OKAY, id, arg0, "");
            } else if (command == CLSE) {
                if (arg0 != 0) send(CLSE, id, arg0, "");
                return new String(text.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    private void send(int command, int arg0, int arg1, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        int sum = 0;
        for (byte b : body) sum += b & 0xff;
        out.write(ByteBuffer.allocate(24 + body.length).order(ByteOrder.LITTLE_ENDIAN).putInt(command).putInt(arg0)
                .putInt(arg1).putInt(body.length).putInt(sum).putInt(~command).put(body).array());
        out.flush();
    }

    private void receive() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        command = b.getInt();
        arg0 = b.getInt();
        arg1 = b.getInt();
        int size = b.getInt();
        if (size < 0 || size > 1 << 20) throw new IOException("Unexpected adb message");
        data = new byte[size];
        in.readFully(data);
    }

    private static int command(String s) {
        return s.charAt(0) | s.charAt(1) << 8 | s.charAt(2) << 16 | s.charAt(3) << 24;
    }

    @Override public void close() {
        try {
            plain.close();
        } catch (IOException ignored) {
            // Already gone.
        }
    }
}
