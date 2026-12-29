package com.bigdark.tinyasr;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/** Inserts live edited Persian & English text directly into the focused textbox. */
public class VoiceAccessibilityService extends AccessibilityService {
    private static volatile VoiceAccessibilityService sInstance;

    private String mPrefix = "";
    private String mSuffix = "";
    private boolean mHasSession = false;

    public static VoiceAccessibilityService getInstance() {
        return sInstance;
    }

    public static boolean isConnected() {
        return sInstance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) sInstance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Focus lookup happens on-demand via findFocus(FOCUS_INPUT).
    }

    private AccessibilityNodeInfo getEditableFocus() {
        AccessibilityNodeInfo node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null) return null;
        if (node.isEditable()) return node;
        return null;
    }

    /** Snapshots existing text around the cursor so dictation never overwrites it. */
    public synchronized void beginSession() {
        mPrefix = "";
        mSuffix = "";
        mHasSession = true;

        AccessibilityNodeInfo node = getEditableFocus();
        if (node == null) return;

        boolean showingHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText();
        CharSequence cs = showingHint ? "" : node.getText();
        String existing = cs != null ? cs.toString() : "";

        int selStart = node.getTextSelectionStart();
        int selEnd = node.getTextSelectionEnd();
        if (selStart < 0 || selStart > existing.length()) selStart = existing.length();
        if (selEnd < selStart || selEnd > existing.length()) selEnd = selStart;

        mPrefix = existing.substring(0, selStart);
        mSuffix = existing.substring(selEnd);
    }

    /** Atomically replaces the current session's spoken text inside the focused field. */
    public synchronized boolean updateText(String spokenText, boolean allowPasteFallback) {
        if (!mHasSession) beginSession();
        AccessibilityNodeInfo node = getEditableFocus();
        if (node == null) {
            if (allowPasteFallback && !spokenText.isEmpty()) {
                copyToClipboard(spokenText);
            }
            return false;
        }

        String text = spokenText != null ? spokenText : "";
        boolean needLeadSpace = !mPrefix.isEmpty() && !text.isEmpty()
                && !Character.isWhitespace(mPrefix.charAt(mPrefix.length() - 1))
                && !isLeadingPunct(text.charAt(0));
        String inserted = needLeadSpace ? (" " + text) : text;
        String combined = mPrefix + inserted + mSuffix;
        int cursor = mPrefix.length() + inserted.length();

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined);
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok) {
            Bundle sel = new Bundle();
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor);
            sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor);
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
            return true;
        }

        if (allowPasteFallback && !inserted.isEmpty()) {
            copyToClipboard(inserted);
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        }
        return false;
    }

    public synchronized void endSession() {
        mHasSession = false;
        mPrefix = "";
        mSuffix = "";
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("TinyASR", text));
        }
    }

    private static boolean isLeadingPunct(char c) {
        return c == '.' || c == ',' || c == '!' || c == '?' || c == ':' || c == ';'
                || c == '،' || c == '؛' || c == '؟';
    }
}
