package android.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JVM-desktop shim for android.util.Log, delegating to SLF4J (the desktop logging
 * backend wired by the :desktop module).
 */
public final class Log {
    public static final int VERBOSE = 2;
    public static final int DEBUG = 3;
    public static final int INFO = 4;
    public static final int WARN = 5;
    public static final int ERROR = 6;
    public static final int ASSERT = 7;

    private Log() {
    }

    private static Logger logger(String tag) {
        return LoggerFactory.getLogger(tag);
    }

    public static int v(String tag, String msg) {
        logger(tag).trace(msg);
        return 0;
    }

    public static int d(String tag, String msg) {
        logger(tag).debug(msg);
        return 0;
    }

    public static int i(String tag, String msg) {
        logger(tag).info(msg);
        return 0;
    }

    public static int w(String tag, String msg) {
        logger(tag).warn(msg);
        return 0;
    }

    public static int e(String tag, String msg) {
        logger(tag).error(msg);
        return 0;
    }

    public static int w(String tag, String msg, Throwable tr) {
        logger(tag).warn(msg, tr);
        return 0;
    }

    public static int e(String tag, String msg, Throwable tr) {
        logger(tag).error(msg, tr);
        return 0;
    }
}
