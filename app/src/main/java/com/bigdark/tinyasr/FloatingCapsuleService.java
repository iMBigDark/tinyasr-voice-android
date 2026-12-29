package com.bigdark.tinyasr;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.atomic.AtomicBoolean;

/** Minimal, draggable floating capsule overlay with live EN/FA voice typing. */
public class FloatingCapsuleService extends Service {
    public static final String ACTION_START = "com.bigdark.tinyasr.action.START";
    public static final String ACTION_STOP = "com.bigdark.tinyasr.action.STOP";
    public static final String ACTION_REFRESH = "com.bigdark.tinyasr.action.REFRESH";

    private static final String CHANNEL_ID = "tinyasr_capsule";
    private static final int NOTIF_ID = 1001;
    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_SAMPLES = 1600; // 100 ms

    private static volatile boolean sRunning = false;

    private WindowManager mWm;
    private WindowManager.LayoutParams mParams;
    private LinearLayout mRoot;
    private LinearLayout mCapsule;
    private TextView mPreview;
    private ImageView mMicBtn;
    private TextView mLangChip;
    private TextView mLiveChip;
    private TextView mCollapseBtn;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final AtomicBoolean mRecording = new AtomicBoolean(false);
    private Thread mRecordThread;
    private String mLanguage = "fa";
    private boolean mLiveMode = true;
    private boolean mCollapsed = false;

    public static boolean isRunning() {
        return sRunning;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
        mLanguage = AppPrefs.getLanguage(this);
        mLiveMode = AppPrefs.isLiveMode(this);
        mCollapsed = AppPrefs.isCollapsed(this);
        createNotificationChannel();
        startForegroundSafe(false);
        if (Settings.canDrawOverlays(this)) {
            buildOverlay();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopRecording();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_REFRESH.equals(action)) {
            mLanguage = AppPrefs.getLanguage(this);
            mLiveMode = AppPrefs.isLiveMode(this);
            updateCapsuleUi();
        }
        if (mRoot == null && Settings.canDrawOverlays(this)) {
            buildOverlay();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        sRunning = false;
        stopRecording();
        if (mRoot != null && mWm != null) {
            try {
                mWm.removeView(mRoot);
            } catch (IllegalArgumentException ignored) {}
            mRoot = null;
        }
        super.onDestroy();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void startForegroundSafe(boolean listening) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, FloatingCapsuleService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        nb.setSmallIcon(R.drawable.ic_mic_capsule)
                .setContentTitle(listening ? getString(R.string.notif_listening) : getString(R.string.notif_title))
                .setContentText("fa".equals(mLanguage) ? "فارسی · Tap capsule to speak" : "English · Tap capsule to speak")
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Close", stopPi).build());

        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            int type = hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    : 0;
            if (type != 0) {
                startForeground(NOTIF_ID, n, type);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private int dp(float val) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void buildOverlay() {
        mWm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (mWm == null) return;

        mRoot = new LinearLayout(this);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mRoot.setGravity(Gravity.CENTER_HORIZONTAL);

        // Live preview chip above the capsule (hidden when idle)
        mPreview = new TextView(this);
        mPreview.setTextColor(Color.parseColor("#F5F7FF"));
        mPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        mPreview.setMaxWidth(dp(240));
        mPreview.setMaxLines(2);
        mPreview.setEllipsize(TextUtils.TruncateAt.START);
        mPreview.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable prevBg = new GradientDrawable();
        prevBg.setColor(Color.parseColor("#E614161D"));
        prevBg.setCornerRadius(dp(14));
        prevBg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        mPreview.setBackground(prevBg);
        mPreview.setVisibility(View.GONE);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        prevLp.bottomMargin = dp(6);
        mRoot.addView(mPreview, prevLp);

        // Compact floating capsule pill
        mCapsule = new LinearLayout(this);
        mCapsule.setOrientation(LinearLayout.HORIZONTAL);
        mCapsule.setGravity(Gravity.CENTER_VERTICAL);
        mCapsule.setPadding(dp(5), dp(5), dp(6), dp(5));

        mMicBtn = new ImageView(this);
        mMicBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        mMicBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        mCapsule.addView(mMicBtn, micLp);

        mLangChip = new TextView(this);
        mLangChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        mLangChip.setTypeface(Typeface.DEFAULT_BOLD);
        mLangChip.setGravity(Gravity.CENTER);
        mLangChip.setPadding(dp(9), dp(4), dp(9), dp(4));
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(26));
        langLp.leftMargin = dp(6);
        mCapsule.addView(mLangChip, langLp);

        mLiveChip = new TextView(this);
        mLiveChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        mLiveChip.setTypeface(Typeface.DEFAULT_BOLD);
        mLiveChip.setGravity(Gravity.CENTER);
        mLiveChip.setPadding(dp(7), dp(4), dp(7), dp(4));
        LinearLayout.LayoutParams liveLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(26));
        liveLp.leftMargin = dp(5);
        mCapsule.addView(mLiveChip, liveLp);

        mCollapseBtn = new TextView(this);
        mCollapseBtn.setText("−");
        mCollapseBtn.setTextColor(Color.parseColor("#B5BFD4"));
        mCollapseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        mCollapseBtn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(dp(24), dp(26));
        colLp.leftMargin = dp(2);
        mCapsule.addView(mCollapseBtn, colLp);

        mRoot.addView(mCapsule);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        mParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        mParams.gravity = Gravity.TOP | Gravity.START;
        mParams.x = AppPrefs.getCapsuleX(this, dp(24));
        mParams.y = AppPrefs.getCapsuleY(this, dp(240));

        attachDrag(mCapsule, null);
        attachDrag(mMicBtn, this::toggleRecording);
        attachDrag(mLangChip, this::toggleLanguage);
        attachDrag(mLiveChip, this::toggleLiveMode);
        attachDrag(mCollapseBtn, () -> {
            mCollapsed = true;
            AppPrefs.setCollapsed(this, true);
            updateCapsuleUi();
        });

        // Long-press mic while collapsed expands back to the full capsule.
        mMicBtn.setOnLongClickListener(v -> {
            if (mCollapsed) {
                mCollapsed = false;
                AppPrefs.setCollapsed(this, false);
                updateCapsuleUi();
                return true;
            }
            return false;
        });

        updateCapsuleUi();
        mWm.addView(mRoot, mParams);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachDrag(View view, Runnable onTap) {
        view.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY;
            private int startX, startY;
            private boolean dragged;
            private long downTime;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = mParams.x;
                        startY = mParams.y;
                        dragged = false;
                        downTime = System.currentTimeMillis();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                            dragged = true;
                            mParams.x = startX + Math.round(dx);
                            mParams.y = startY + Math.round(dy);
                            if (mWm != null && mRoot != null) {
                                mWm.updateViewLayout(mRoot, mParams);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragged) {
                            AppPrefs.setCapsulePos(FloatingCapsuleService.this, mParams.x, mParams.y);
                        } else if (mCollapsed && view == mMicBtn && System.currentTimeMillis() - downTime > 450) {
                            mCollapsed = false;
                            AppPrefs.setCollapsed(FloatingCapsuleService.this, false);
                            updateCapsuleUi();
                        } else if (onTap != null) {
                            onTap.run();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void updateCapsuleUi() {
        if (mCapsule == null) return;
        boolean rec = mRecording.get();

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#EB151821"));
        pillBg.setCornerRadius(dp(999));
        pillBg.setStroke(dp(1), rec ? Color.parseColor("#CCF38BA8") : Color.parseColor("#33FFFFFF"));
        mCapsule.setBackground(pillBg);

        GradientDrawable micBg = new GradientDrawable();
        micBg.setShape(GradientDrawable.OVAL);
        micBg.setColor(rec ? Color.parseColor("#F38BA8") : Color.parseColor("#2A3040"));
        mMicBtn.setBackground(micBg);
        mMicBtn.setImageResource(rec ? R.drawable.ic_stop : R.drawable.ic_mic_capsule);
        mMicBtn.setColorFilter(rec ? Color.parseColor("#11111B") : Color.parseColor("#F2F4F8"));

        boolean isFa = "fa".equals(mLanguage);
        GradientDrawable langBg = new GradientDrawable();
        langBg.setCornerRadius(dp(999));
        langBg.setColor(isFa ? Color.parseColor("#A6E3A1") : Color.parseColor("#74C7EC"));
        mLangChip.setBackground(langBg);
        mLangChip.setTextColor(Color.parseColor("#11111B"));
        mLangChip.setText(isFa ? "FA" : "EN");

        GradientDrawable liveBg = new GradientDrawable();
        liveBg.setCornerRadius(dp(999));
        liveBg.setColor(mLiveMode ? Color.parseColor("#3374C7EC") : Color.parseColor("#26FFFFFF"));
        liveBg.setStroke(dp(1), mLiveMode ? Color.parseColor("#8874C7EC") : Color.parseColor("#22FFFFFF"));
        mLiveChip.setBackground(liveBg);
        mLiveChip.setTextColor(mLiveMode ? Color.parseColor("#74C7EC") : Color.parseColor("#9AA3B5"));
        mLiveChip.setText(mLiveMode ? "LIVE" : "END");

        int vis = mCollapsed ? View.GONE : View.VISIBLE;
        mLangChip.setVisibility(vis);
        mLiveChip.setVisibility(vis);
        mCollapseBtn.setVisibility(vis);

        if (!rec && mPreview != null) {
            mPreview.setVisibility(View.GONE);
        }
    }

    private void toggleLanguage() {
        mLanguage = "en".equals(mLanguage) ? "fa" : "en";
        AppPrefs.setLanguage(this, mLanguage);
        updateCapsuleUi();
        startForegroundSafe(mRecording.get());
        if (mRecording.get()) {
            stopRecording();
            mMain.postDelayed(this::startRecording, 150);
        }
    }

    private void toggleLiveMode() {
        mLiveMode = !mLiveMode;
        AppPrefs.setLiveMode(this, mLiveMode);
        updateCapsuleUi();
        toast(mLiveMode ? "Live typing: ON" : "Live typing: On stop");
    }

    private void toggleRecording() {
        if (mRecording.get()) {
            stopRecording();
        } else {
            startRecording();
        }
    }

    private void toast(String msg) {
        mMain.post(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }

    @SuppressLint("MissingPermission")
    private void startRecording() {
        if (mRecording.get()) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Grant microphone permission in TinyASR Voice");
            return;
        }
        if (!ModelManager.areModelsReady(this)) {
            toast("Download the en-fa model in TinyASR Voice first");
            return;
        }

        mRecording.set(true);
        updateCapsuleUi();
        startForegroundSafe(true);
        showPreview("Listening…", "fa".equals(mLanguage));

        final String lang = mLanguage;
        final boolean live = mLiveMode;
        final int threads = AppPrefs.getThreads(this);

        mRecordThread = new Thread(() -> runSession(lang, live, threads), "tinyasr-rec");
        mRecordThread.start();
    }

    private void stopRecording() {
        mRecording.set(false);
        mMain.post(() -> {
            updateCapsuleUi();
            startForegroundSafe(false);
        });
    }

    @SuppressLint("MissingPermission")
    private void runSession(String lang, boolean live, int threads) {
        if (!TinyAsrEngine.ensureLoaded(ModelManager.asrFile(this), ModelManager.vadFile(this), threads)) {
            toast("Model load failed: " + TinyAsrEngine.lastError());
            mRecording.set(false);
            mMain.post(this::updateCapsuleUi);
            return;
        }

        VoiceAccessibilityService acc = VoiceAccessibilityService.getInstance();
        if (acc != null) {
            acc.beginSession();
        }

        TinyAsrEngine.Session session = TinyAsrEngine.newSession(lang, 1);
        if (session == null) {
            toast("Session error: " + TinyAsrEngine.lastError());
            mRecording.set(false);
            mMain.post(this::updateCapsuleUi);
            if (acc != null) acc.endSession();
            return;
        }

        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf, CHUNK_SAMPLES * 4);
        AudioRecord rec = null;
        TinyAsrEngine.TranscriptState state = new TinyAsrEngine.TranscriptState();
        String lastPushed = "";

        try {
            rec = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
            );
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioRecord init failed");
            }
            rec.startRecording();
            short[] pcm = new short[CHUNK_SAMPLES];

            while (mRecording.get()) {
                int read = rec.read(pcm, 0, pcm.length);
                if (read <= 0) continue;

                String evJson = session.push(pcm, read);
                state.applyEventsJson(evJson);
                String text = state.getFullText();
                if (!text.equals(lastPushed)) {
                    lastPushed = text;
                    showPreview(text, "fa".equals(lang));
                    if (live && acc != null) {
                        acc.updateText(text, false);
                    }
                }
            }

            // Final flush
            String finalJson = session.finish();
            state.applyEventsJson(finalJson);
            String finalText = state.getCommittedText();
            if (finalText.isEmpty()) finalText = state.getFullText();

            if (acc != null) {
                if (!finalText.isEmpty()) {
                    acc.updateText(finalText, true);
                }
                acc.endSession();
            }
        } catch (Exception e) {
            toast("Mic error: " + e.getMessage());
            if (acc != null) acc.endSession();
        } finally {
            session.close();
            if (rec != null) {
                try {
                    rec.stop();
                } catch (IllegalStateException ignored) {}
                rec.release();
            }
            mRecording.set(false);
            mMain.post(() -> {
                updateCapsuleUi();
                startForegroundSafe(false);
                if (mPreview != null) mPreview.setVisibility(View.GONE);
            });
        }
    }

    private void showPreview(String text, boolean rtl) {
        mMain.post(() -> {
            if (mPreview == null) return;
            if (text == null || text.isEmpty()) {
                mPreview.setVisibility(View.GONE);
                return;
            }
            mPreview.setText(text);
            mPreview.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            mPreview.setVisibility(View.VISIBLE);
        });
    }
}
