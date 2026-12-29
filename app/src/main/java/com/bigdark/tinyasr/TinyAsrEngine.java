package com.bigdark.tinyasr;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/** Thin thread-safe JNI wrapper around dkaraush/tinyasr C API. */
public final class TinyAsrEngine {
    static {
        System.loadLibrary("tinyasr_jni");
    }

    private static final Object LOCK = new Object();
    private static long sModelHandle = 0;
    private static int sLoadedThreads = -1;

    private TinyAsrEngine() {}

    private static native String nativeLastError();
    private static native int nativePinBigCores();
    private static native long nativeLoad(String asrPath, String vadPath, int threads);
    private static native void nativeFree(long handle);
    private static native long nativeSessionNew(long modelHandle, String lang, int beam);
    private static native String nativeSessionPush(long sessionHandle, short[] pcm, int len);
    private static native String nativeSessionFinish(long sessionHandle);
    private static native void nativeSessionFree(long sessionHandle);

    public static boolean isLoaded() {
        synchronized (LOCK) {
            return sModelHandle != 0;
        }
    }

    public static String lastError() {
        return nativeLastError();
    }

    public static boolean ensureLoaded(File asrFile, File vadFile, int threads) {
        synchronized (LOCK) {
            if (sModelHandle != 0 && sLoadedThreads == threads) {
                return true;
            }
            if (sModelHandle != 0) {
                nativeFree(sModelHandle);
                sModelHandle = 0;
            }
            if (!asrFile.isFile() || !vadFile.isFile()) {
                return false;
            }
            long h = nativeLoad(asrFile.getAbsolutePath(), vadFile.getAbsolutePath(), threads);
            if (h == 0) {
                return false;
            }
            sModelHandle = h;
            sLoadedThreads = threads;
            return true;
        }
    }

    public static void unload() {
        synchronized (LOCK) {
            if (sModelHandle != 0) {
                nativeFree(sModelHandle);
                sModelHandle = 0;
                sLoadedThreads = -1;
            }
        }
    }

    public static final class TranscriptState {
        private final StringBuilder committed = new StringBuilder();
        private boolean hasCommittedWords = false;
        private String partial = "";

        public void reset() {
            committed.setLength(0);
            hasCommittedWords = false;
            partial = "";
        }

        public void applyEventsJson(String json) {
            if (json == null || json.isEmpty()) return;
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject ev = arr.getJSONObject(i);
                    String type = ev.optString("type", "");
                    if ("commit".equals(type)) {
                        JSONArray words = ev.optJSONArray("words");
                        if (words != null && words.length() > 0) {
                            appendWords(committed, words, hasCommittedWords);
                            hasCommittedWords = true;
                            partial = "";
                        }
                    } else if ("replace".equals(type)) {
                        JSONArray words = ev.optJSONArray("words");
                        committed.setLength(0);
                        hasCommittedWords = false;
                        if (words != null && words.length() > 0) {
                            appendWords(committed, words, false);
                            hasCommittedWords = true;
                        }
                        partial = "";
                    } else if ("partial".equals(type)) {
                        StringBuilder draft = new StringBuilder();
                        boolean prior = hasCommittedWords;
                        JSONArray open = ev.optJSONArray("open");
                        if (open != null && open.length() > 0) {
                            appendWords(draft, open, prior);
                            prior = true;
                        }
                        JSONArray tail = ev.optJSONArray("tail");
                        if (tail != null && tail.length() > 0) {
                            appendWords(draft, tail, prior);
                        }
                        partial = draft.toString();
                    }
                }
            } catch (Exception ignored) {
                // Keep previous valid text on unexpected JSON payloads.
            }
        }

        private static void appendWords(StringBuilder out, JSONArray words, boolean hadPrior) {
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.optJSONObject(i);
                if (w == null) continue;
                String text = w.optString("text", "");
                if (text.isEmpty()) continue;
                boolean join = w.optBoolean("join", false);
                if ((i > 0 || hadPrior) && !join) {
                    out.append(' ');
                }
                out.append(text);
            }
        }

        public String getFullText() {
            return (committed.toString() + partial).trim();
        }

        public String getCommittedText() {
            return committed.toString().trim();
        }
    }

    public static final class Session implements AutoCloseable {
        private long handle;

        Session(long handle) {
            this.handle = handle;
        }

        public String push(short[] pcm, int len) {
            if (handle == 0 || len <= 0) return "[]";
            return nativeSessionPush(handle, pcm, len);
        }

        public String finish() {
            if (handle == 0) return "[]";
            return nativeSessionFinish(handle);
        }

        @Override
        public void close() {
            if (handle != 0) {
                nativeSessionFree(handle);
                handle = 0;
            }
        }
    }

    public static Session newSession(String lang, int beam) {
        synchronized (LOCK) {
            if (sModelHandle == 0) return null;
            nativePinBigCores();
            long s = nativeSessionNew(sModelHandle, lang, beam);
            return s == 0 ? null : new Session(s);
        }
    }
}
