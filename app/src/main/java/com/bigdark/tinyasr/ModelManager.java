package com.bigdark.tinyasr;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.zip.GZIPInputStream;

/** Downloads/extracts and SHA-256 verifies the en-fa model and Silero VAD files. */
public final class ModelManager {
    private static final String BASE =
            "https://raw.githubusercontent.com/dkaraush/tinyasr/b96f6cd1c8d98f86b74098f58cad70a89b64b7c6/models/";

    private static final String ASR_ASSET = "models/en-fa.tzf.gz";
    private static final String VAD_ASSET = "models/silero_vad.onnx.gz";

    private static final String ASR_URL = BASE + "en-fa.tzf.gz";
    private static final String VAD_URL = BASE + "silero_vad.onnx.gz";

    private static final String ASR_SHA256 = "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411";
    private static final String VAD_SHA256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13";

    private static final long ASR_GZ_SIZE = 30111631L;
    private static final long VAD_GZ_SIZE = 1936861L;

    public interface Listener {
        void onProgress(String label, int percent);
        void onDone(boolean ok, String error);
    }

    private ModelManager() {}

    public static File modelsDir(Context ctx) {
        return new File(ctx.getFilesDir(), "models");
    }

    public static File asrFile(Context ctx) {
        return new File(modelsDir(ctx), "en-fa.tzf");
    }

    public static File vadFile(Context ctx) {
        return new File(modelsDir(ctx), "silero_vad.onnx");
    }

    public static boolean areModelsReady(Context ctx) {
        File a = asrFile(ctx);
        File v = vadFile(ctx);
        return a.isFile() && a.length() > 10_000_000L && v.isFile() && v.length() > 100_000L;
    }

    public static boolean hasBundledAssets(Context ctx) {
        try {
            AssetManager am = ctx.getAssets();
            String[] list = am.list("models");
            if (list == null) return false;
            boolean hasAsr = false, hasVad = false;
            for (String f : list) {
                if ("en-fa.tzf.gz".equals(f)) hasAsr = true;
                if ("silero_vad.onnx.gz".equals(f)) hasVad = true;
            }
            return hasAsr && hasVad;
        } catch (IOException e) {
            return false;
        }
    }

    public static void ensureModelsAsync(Context ctx, Listener listener) {
        final Context appCtx = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                File dir = modelsDir(appCtx);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("Cannot create models directory");
                }
                if (!areModelsReady(appCtx)) {
                    if (hasBundledAssets(appCtx)) {
                        extractAssetGzip(appCtx, VAD_ASSET, vadFile(appCtx), listener, "Extracting VAD…", 10);
                        extractAssetGzip(appCtx, ASR_ASSET, asrFile(appCtx), listener, "Extracting en-fa model…", 60);
                    } else {
                        downloadAndGunzip(VAD_URL, VAD_SHA256, VAD_GZ_SIZE, vadFile(appCtx),
                                listener, "Downloading VAD…", 0, 10);
                        downloadAndGunzip(ASR_URL, ASR_SHA256, ASR_GZ_SIZE, asrFile(appCtx),
                                listener, "Downloading en-fa model (~30 MB)…", 10, 100);
                    }
                }
                listener.onProgress("Ready", 100);
                listener.onDone(true, "");
            } catch (Exception e) {
                listener.onDone(false, e.getMessage() != null ? e.getMessage() : e.toString());
            }
        }, "tinyasr-model-setup").start();
    }

    private static void extractAssetGzip(
            Context ctx, String assetPath, File outFile,
            Listener listener, String label, int pct) throws IOException {
        listener.onProgress(label, pct);
        File tmp = new File(outFile.getAbsolutePath() + ".tmp");
        try (InputStream raw = ctx.getAssets().open(assetPath);
             GZIPInputStream gz = new GZIPInputStream(new BufferedInputStream(raw));
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = gz.read(buf)) != -1) {
                fos.write(buf, 0, n);
            }
        }
        if (outFile.exists() && !outFile.delete()) {
            throw new IOException("Failed replacing " + outFile.getName());
        }
        if (!tmp.renameTo(outFile)) {
            throw new IOException("Failed renaming " + tmp.getName());
        }
    }

    private static void downloadAndGunzip(
            String urlStr, String expectedSha256, long expectedGzSize, File outFile,
            Listener listener, String label, int pctStart, int pctEnd) throws Exception {
        File tmp = new File(outFile.getAbsolutePath() + ".tmp");
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(45000);
        conn.setInstanceFollowRedirects(true);

        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            throw new IOException("HTTP " + code + " downloading " + outFile.getName());
        }

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long total = conn.getContentLengthLong() > 0 ? conn.getContentLengthLong() : expectedGzSize;

        try (CountingInputStream counter = new CountingInputStream(new BufferedInputStream(conn.getInputStream()));
             DigestInputStream digestIn = new DigestInputStream(counter, md);
             GZIPInputStream gz = new GZIPInputStream(digestIn);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            int n;
            int lastPct = -1;
            while ((n = gz.read(buf)) != -1) {
                fos.write(buf, 0, n);
                int frac = (int) Math.min(100, (counter.bytesRead * 100L) / Math.max(1L, total));
                int pct = pctStart + (frac * (pctEnd - pctStart)) / 100;
                if (pct != lastPct) {
                    lastPct = pct;
                    listener.onProgress(label, pct);
                }
            }
            // Drain any remaining gzip trailer bytes for accurate SHA-256.
            byte[] drain = new byte[4096];
            while (digestIn.read(drain) != -1) {
                // drain
            }
        } finally {
            conn.disconnect();
        }

        String actualSha = bytesToHex(md.digest());
        if (!expectedSha256.equalsIgnoreCase(actualSha)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("SHA-256 mismatch for " + outFile.getName());
        }
        if (outFile.exists() && !outFile.delete()) {
            throw new IOException("Failed replacing " + outFile.getName());
        }
        if (!tmp.renameTo(outFile)) {
            throw new IOException("Failed renaming " + tmp.getName());
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static final class CountingInputStream extends java.io.FilterInputStream {
        long bytesRead = 0;

        CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) bytesRead++;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) bytesRead += n;
            return n;
        }
    }
}
