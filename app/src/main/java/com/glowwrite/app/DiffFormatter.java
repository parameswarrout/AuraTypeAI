package com.glowwrite.app;

import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight zero-dependency word-level LCS diff formatter for RewriteActivity.
 * Shows removed words in muted strikethrough red and added/updated words in emerald tint.
 */
public final class DiffFormatter {

    private static final int COLOR_DEL = Color.parseColor("#FCA5A5");
    private static final int COLOR_ADD = Color.parseColor("#5EEAD4");
    private static final int BG_ADD = Color.parseColor("#245EEAD4");
    private static final int MAX_WORDS = 160;

    private DiffFormatter() {
    }

    public static CharSequence formatDiff(String original, String rewritten) {
        String orig = original != null ? original.trim() : "";
        String rew = rewritten != null ? rewritten.trim() : "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (orig.isEmpty()) {
            out.append(rew);
            return out;
        }
        if (rew.isEmpty()) {
            appendDeleted(out, orig);
            return out;
        }

        String[] a = orig.split("\\s+");
        String[] b = rew.split("\\s+");
        if (a.length > MAX_WORDS || b.length > MAX_WORDS) {
            appendDeleted(out, orig);
            out.append("\n\n");
            appendAdded(out, rew);
            return out;
        }

        int n = a.length;
        int m = b.length;
        int[][] dp = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                if (a[i].equals(b[j])) {
                    dp[i][j] = 1 + dp[i + 1][j + 1];
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }

        List<String[]> ops = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a[i].equals(b[j])) {
                ops.add(new String[]{"=", a[i]});
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                ops.add(new String[]{"-", a[i]});
                i++;
            } else {
                ops.add(new String[]{"+", b[j]});
                j++;
            }
        }
        while (i < n) {
            ops.add(new String[]{"-", a[i++]});
        }
        while (j < m) {
            ops.add(new String[]{"+", b[j++]});
        }

        for (int k = 0; k < ops.size(); k++) {
            if (k > 0) out.append(" ");
            String[] op = ops.get(k);
            if ("-".equals(op[0])) {
                appendDeleted(out, op[1]);
            } else if ("+".equals(op[0])) {
                appendAdded(out, op[1]);
            } else {
                int start = out.length();
                out.append(op[1]);
                out.setSpan(new ForegroundColorSpan(GlassUi.TEXT_PRIMARY), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return out;
    }

    private static void appendDeleted(SpannableStringBuilder out, String word) {
        int start = out.length();
        out.append(word);
        int end = out.length();
        out.setSpan(new ForegroundColorSpan(COLOR_DEL), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void appendAdded(SpannableStringBuilder out, String word) {
        int start = out.length();
        out.append(word);
        int end = out.length();
        out.setSpan(new ForegroundColorSpan(COLOR_ADD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new BackgroundColorSpan(BG_ADD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
