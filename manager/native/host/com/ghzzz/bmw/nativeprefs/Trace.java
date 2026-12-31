package com.ghzzz.bmw.nativeprefs;

import android.util.Log;
import java.util.HashSet;

/** One line per fixed stage per Settings process. Never pass intents, identities or error messages. */
final class Trace {
    static final String TAG = "BMWSettings";
    interface Sink { void write(String message); }
    private static final HashSet<String> seen = new HashSet<>();
    private static volatile Sink sink;

    static void enable(Sink logger) { sink = logger; }

    static synchronized void note(String stage) {
        Sink logger = sink;
        if (logger == null || !seen.add(stage)) return;
        String message = "017 " + stage;
        try { Log.i(TAG, message); } catch (Throwable ignored) {}
        try { logger.write(message); } catch (Throwable ignored) {}
    }

    static boolean reject(String stage) {
        note(stage);
        return false;
    }
}
