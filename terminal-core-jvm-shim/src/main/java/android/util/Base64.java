package android.util;

import java.nio.charset.StandardCharsets;

/**
 * JVM-desktop shim for android.util.Base64, delegating to java.util.Base64. Only the
 * overloads terminal-core actually calls are provided (decode used by the OSC 52
 * clipboard handler in TerminalEmulator).
 */
public final class Base64 {
    public static final int DEFAULT = 0;
    public static final int NO_PADDING = 1;
    public static final int NO_WRAP = 2;
    public static final int CRLF = 4;
    public static final int URL_SAFE = 8;
    public static final int NO_CLOSE = 16;

    private Base64() {
    }

    public static byte[] decode(String str, int flags) {
        String compact = str.replaceAll("\\s", "");
        java.util.Base64.Decoder decoder = (flags & URL_SAFE) != 0
                ? java.util.Base64.getUrlDecoder()
                : java.util.Base64.getMimeDecoder();
        try {
            return decoder.decode(compact);
        } catch (IllegalArgumentException e) {
            int padding = (4 - compact.length() % 4) % 4;
            return decoder.decode(compact + "=".repeat(padding));
        }
    }

    public static byte[] decode(byte[] input, int flags) {
        return decode(new String(input, StandardCharsets.US_ASCII), flags);
    }

    public static String encodeToString(byte[] input, int flags) {
        java.util.Base64.Encoder encoder = (flags & URL_SAFE) != 0
                ? java.util.Base64.getUrlEncoder()
                : java.util.Base64.getEncoder();
        if ((flags & NO_PADDING) != 0) {
            encoder = encoder.withoutPadding();
        }
        return encoder.encodeToString(input);
    }
}
