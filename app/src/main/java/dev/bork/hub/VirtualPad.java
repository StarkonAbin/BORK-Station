package dev.bork.hub;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * A game controller that exists only in software. Runs in {@link Helper}: Android's own "uinput" tool
 * creates it, so games see an ordinary Xbox controller.
 */
final class VirtualPad {
    static final String NAME = "BORK Gamepad";
    static final int KEY = 1, AXIS = 3;
    static final int A = 304, B = 305, X = 307, Y = 308, LB = 310, RB = 311, SELECT = 314, START = 315,
            L3 = 317, R3 = 318;
    static final int LEFT_X = 0, LEFT_Y = 1, LT = 2, RIGHT_X = 3, RIGHT_Y = 4, RT = 5, HAT_X = 16, HAT_Y = 17;
    static final int STICK_MAX = 32767, TRIGGER_MAX = 255;

    private final Process tool;
    private final OutputStream out;

    VirtualPad() throws IOException {
        tool = new ProcessBuilder("uinput", "-").redirectErrorStream(true)
                .redirectOutput(new java.io.File("/dev/null")).start();
        out = tool.getOutputStream();
        StringBuilder axes = new StringBuilder();
        for (int code : new int[] {LEFT_X, LEFT_Y, LT, RIGHT_X, RIGHT_Y, RT, HAT_X, HAT_Y}) {
            boolean trigger = code == LT || code == RT, hat = code >= HAT_X;
            int max = trigger ? TRIGGER_MAX : hat ? 1 : STICK_MAX;
            axes.append(axes.length() == 0 ? "" : ",").append("{\"code\":").append(code)
                    .append(",\"info\":{\"value\":0,\"minimum\":").append(trigger ? 0 : -max)
                    .append(",\"maximum\":").append(max).append(",\"fuzz\":0,\"flat\":0,\"resolution\":0}}");
        }
        write("{\"id\":1,\"command\":\"register\",\"name\":\"" + NAME + "\",\"vid\":1118,\"pid\":654,\"bus\":\"usb\","
                + "\"configuration\":[{\"type\":100,\"data\":[1,3]},"
                + "{\"type\":101,\"data\":[304,305,307,308,310,311,314,315,316,317,318]},"
                + "{\"type\":103,\"data\":[0,1,2,3,4,5,16,17]}],\"abs_info\":[" + axes + "]}\n");
    }

    boolean isAlive() { return tool.isAlive(); }

    void send(int type, int code, int value) throws IOException {
        write("{\"id\":1,\"command\":\"inject\",\"events\":[" + type + "," + code + "," + value + ",0,0,0]}\n");
    }

    private void write(String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    void close() { tool.destroy(); }
}
