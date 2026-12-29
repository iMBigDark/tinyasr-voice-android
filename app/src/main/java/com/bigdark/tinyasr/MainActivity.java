package com.bigdark.tinyasr;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Minimal dark setup screen for TinyASR Voice (pure Android Views, zero extra dependencies). */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 42;

    private TextView mModelStatus;
    private ProgressBar mModelProgress;
    private Button mDownloadBtn;

    private TextView mMicStatus;
    private TextView mOverlayStatus;
    private TextView mAccStatus;
    private Button mToggleCapsuleBtn;
    private Switch mLiveSwitch;
    private Button mLangEnBtn;
    private Button mLangFaBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        refreshState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshState();
    }

    private int dp(float val) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()));
    }

    private GradientDrawable cardBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#1B1E26"));
        d.setCornerRadius(dp(16));
        d.setStroke(dp(1), Color.parseColor("#2B303C"));
        return d;
    }

    private GradientDrawable pillBg(String hex) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(hex));
        d.setCornerRadius(dp(999));
        return d;
    }

    private LinearLayout makeCard(LinearLayout parent, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg());
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.parseColor("#F2F4F8"));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(8);
        card.addView(t, tLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        parent.addView(card, lp);
        return card;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#111318"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(22), dp(16), dp(28));

        TextView header = new TextView(this);
        header.setText("TinyASR Voice");
        header.setTextColor(Color.parseColor("#F2F4F8"));
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(header);

        TextView sub = new TextView(this);
        sub.setText("Offline EN / FA floating capsule voice typing");
        sub.setTextColor(Color.parseColor("#9AA3B5"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.bottomMargin = dp(16);
        root.addView(sub, subLp);

        // Primary toggle capsule button
        mToggleCapsuleBtn = new Button(this);
        mToggleCapsuleBtn.setAllCaps(false);
        mToggleCapsuleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mToggleCapsuleBtn.setTypeface(Typeface.DEFAULT_BOLD);
        mToggleCapsuleBtn.setTextColor(Color.parseColor("#11111B"));
        mToggleCapsuleBtn.setBackground(pillBg("#74C7EC"));
        mToggleCapsuleBtn.setOnClickListener(v -> onToggleCapsule());
        LinearLayout.LayoutParams capBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        capBtnLp.bottomMargin = dp(16);
        root.addView(mToggleCapsuleBtn, capBtnLp);

        // Model card
        LinearLayout modelCard = makeCard(root, "Speech Model (en-fa + Silero VAD)");
        mModelStatus = new TextView(this);
        mModelStatus.setTextColor(Color.parseColor("#9AA3B5"));
        mModelStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        modelCard.addView(mModelStatus);

        mModelProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mModelProgress.setMax(100);
        mModelProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(8);
        modelCard.addView(mModelProgress, prLp);

        mDownloadBtn = new Button(this);
        mDownloadBtn.setAllCaps(false);
        mDownloadBtn.setTextColor(Color.parseColor("#11111B"));
        mDownloadBtn.setBackground(pillBg("#A6E3A1"));
        mDownloadBtn.setText("Prepare / Download Model (~32 MB)");
        mDownloadBtn.setOnClickListener(v -> onDownloadModel());
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        dlLp.topMargin = dp(10);
        modelCard.addView(mDownloadBtn, dlLp);

        // Permissions card
        LinearLayout permCard = makeCard(root, "Permissions");
        mMicStatus = addPermRow(permCard, "Microphone", "Required to capture voice", v -> requestAppPermissions());
        mOverlayStatus = addPermRow(permCard, "Display over other apps", "Required for floating capsule", v -> openOverlaySettings());
        mAccStatus = addPermRow(permCard, "Accessibility typing", "Inserts live text into any app", v -> openAccessibilitySettings());

        // Quick Preferences card
        LinearLayout prefCard = makeCard(root, "Quick Settings");

        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView langLbl = new TextView(this);
        langLbl.setText("Active language");
        langLbl.setTextColor(Color.parseColor("#F2F4F8"));
        langLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        langRow.addView(langLbl, lblLp);

        mLangEnBtn = new Button(this);
        mLangEnBtn.setAllCaps(false);
        mLangEnBtn.setText("EN");
        mLangEnBtn.setOnClickListener(v -> setLang("en"));
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(dp(56), dp(36));
        lbLp.rightMargin = dp(6);
        langRow.addView(mLangEnBtn, lbLp);

        mLangFaBtn = new Button(this);
        mLangFaBtn.setAllCaps(false);
        mLangFaBtn.setText("FA");
        mLangFaBtn.setOnClickListener(v -> setLang("fa"));
        langRow.addView(mLangFaBtn, new LinearLayout.LayoutParams(dp(56), dp(36)));
        prefCard.addView(langRow);

        mLiveSwitch = new Switch(this);
        mLiveSwitch.setText("Live typing while speaking");
        mLiveSwitch.setTextColor(Color.parseColor("#F2F4F8"));
        mLiveSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        mLiveSwitch.setOnCheckedChangeListener((btn, checked) -> {
            AppPrefs.setLiveMode(this, checked);
            notifyCapsuleRefresh();
        });
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(12);
        prefCard.addView(mLiveSwitch, swLp);

        // Test box card
        LinearLayout testCard = makeCard(root, "Test Box");
        EditText testBox = new EditText(this);
        testBox.setHint("Tap here, then tap the floating mic…");
        testBox.setHintTextColor(Color.parseColor("#6E778B"));
        testBox.setTextColor(Color.parseColor("#F2F4F8"));
        testBox.setMinLines(3);
        testBox.setGravity(Gravity.TOP | Gravity.START);
        testBox.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(Color.parseColor("#111318"));
        boxBg.setCornerRadius(dp(10));
        boxBg.setStroke(dp(1), Color.parseColor("#2B303C"));
        testBox.setBackground(boxBg);
        testCard.addView(testBox);

        scroll.addView(root);
        setContentView(scroll);
    }

    private TextView addPermRow(LinearLayout parent, String title, String subtitle, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        row.setOnClickListener(onClick);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.parseColor("#F2F4F8"));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        texts.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(Color.parseColor("#9AA3B5"));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        texts.addView(s);

        row.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(this);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        row.addView(badge);

        parent.addView(row);
        return badge;
    }

    private void setBadge(TextView tv, boolean ok) {
        tv.setText(ok ? "ON" : "Enable");
        tv.setTextColor(Color.parseColor("#11111B"));
        tv.setBackground(pillBg(ok ? "#A6E3A1" : "#F9E2AF"));
    }

    private void refreshState() {
        boolean ready = ModelManager.areModelsReady(this);
        boolean bundled = ModelManager.hasBundledAssets(this);
        mModelStatus.setText(ready
                ? "Ready (en-fa + Silero VAD installed offline)"
                : (bundled ? "Bundled in APK — tap to extract" : "Not downloaded yet (~32 MB once)"));
        mDownloadBtn.setVisibility(ready ? View.GONE : View.VISIBLE);

        boolean micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean overlayOk = Settings.canDrawOverlays(this);
        boolean accOk = VoiceAccessibilityService.isConnected();

        setBadge(mMicStatus, micOk);
        setBadge(mOverlayStatus, overlayOk);
        setBadge(mAccStatus, accOk);

        boolean running = FloatingCapsuleService.isRunning();
        mToggleCapsuleBtn.setText(running ? "Hide Floating Capsule" : "Show Floating Capsule");
        mToggleCapsuleBtn.setBackground(pillBg(running ? "#F38BA8" : "#74C7EC"));

        String lang = AppPrefs.getLanguage(this);
        boolean isEn = "en".equals(lang);
        mLangEnBtn.setBackground(pillBg(isEn ? "#74C7EC" : "#2B303C"));
        mLangEnBtn.setTextColor(Color.parseColor(isEn ? "#11111B" : "#CDD6F4"));
        mLangFaBtn.setBackground(pillBg(!isEn ? "#A6E3A1" : "#2B303C"));
        mLangFaBtn.setTextColor(Color.parseColor(!isEn ? "#11111B" : "#CDD6F4"));

        mLiveSwitch.setChecked(AppPrefs.isLiveMode(this));
    }

    private void setLang(String lang) {
        AppPrefs.setLanguage(this, lang);
        refreshState();
        notifyCapsuleRefresh();
    }

    private void notifyCapsuleRefresh() {
        if (FloatingCapsuleService.isRunning()) {
            Intent i = new Intent(this, FloatingCapsuleService.class);
            i.setAction(FloatingCapsuleService.ACTION_REFRESH);
            startService(i);
        }
    }

    private void onDownloadModel() {
        mDownloadBtn.setEnabled(false);
        mModelProgress.setVisibility(View.VISIBLE);
        mModelProgress.setProgress(0);
        ModelManager.ensureModelsAsync(this, new ModelManager.Listener() {
            @Override
            public void onProgress(String label, int percent) {
                runOnUiThread(() -> {
                    mModelStatus.setText(label + " (" + percent + "%)");
                    mModelProgress.setProgress(percent);
                });
            }

            @Override
            public void onDone(boolean ok, String error) {
                runOnUiThread(() -> {
                    mDownloadBtn.setEnabled(true);
                    mModelProgress.setVisibility(View.GONE);
                    if (!ok) {
                        mModelStatus.setText("Error: " + error);
                        Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show();
                    }
                    refreshState();
                });
            }
        });
    }

    private void requestAppPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS
            }, REQ_PERMS);
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
        }
    }

    private void openOverlaySettings() {
        Intent i = new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())
        );
        startActivity(i);
    }

    private void openAccessibilitySettings() {
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    private void onToggleCapsule() {
        if (FloatingCapsuleService.isRunning()) {
            Intent i = new Intent(this, FloatingCapsuleService.class);
            i.setAction(FloatingCapsuleService.ACTION_STOP);
            startService(i);
            mToggleCapsuleBtn.postDelayed(this::refreshState, 150);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestAppPermissions();
            Toast.makeText(this, "Grant microphone permission first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            openOverlaySettings();
            Toast.makeText(this, "Enable 'Display over other apps' first", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, FloatingCapsuleService.class);
        i.setAction(FloatingCapsuleService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
        mToggleCapsuleBtn.postDelayed(this::refreshState, 200);
    }
}
