package com.glowwrite.app;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight zero-dependency Markdown -> Android Spannable renderer for AI chat responses.
 * Handles headings, bullet lists, fenced code blocks, inline code, bold, and italic text.
 */
public final class MarkdownFormatter {

    private static final int CODE_BG = Color.parseColor("#30000000");
    private static final int CODE_FG = Color.parseColor("#A5F3FC");
    private static final int HEADING_FG = Color.parseColor("#FFFFFF");

    private static final Pattern INLINE_PATTERN = Pattern.compile(
            "`([^`\\n]+)`|\\*\\*([^\\n*]+?)\\*\\*|__([^\\n_]+?)__|(?<!\\*)\\*([^\\n*]+?)\\*(?!\\*)"
    );

    private MarkdownFormatter() {
    }

    public static CharSequence format(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = raw.split("\\r?\\n", -1);
        boolean inCodeBlock = false;
        int codeStart = -1;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();

            if (trimmed.startsWith("```")) {
                if (!inCodeBlock) {
                    inCodeBlock = true;
                    codeStart = out.length();
                } else {
                    inCodeBlock = false;
                    if (codeStart >= 0 && out.length() > codeStart) {
                        out.setSpan(new TypefaceSpan("monospace"), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new ForegroundColorSpan(CODE_FG), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new BackgroundColorSpan(CODE_BG), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new RelativeSizeSpan(0.92f), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    codeStart = -1;
                    if (i < lines.length - 1) out.append("\n");
                }
                continue;
            }

            if (inCodeBlock) {
                out.append(line);
                if (i < lines.length - 1) out.append("\n");
                continue;
            }

            int lineStart = out.length();
            if (trimmed.startsWith("### ")) {
                appendInline(out, trimmed.substring(4));
                out.setSpan(new StyleSpan(Typeface.BOLD), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(HEADING_FG), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(1.06f), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (trimmed.startsWith("## ")) {
                appendInline(out, trimmed.substring(3));
                out.setSpan(new StyleSpan(Typeface.BOLD), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(HEADING_FG), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(1.12f), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (trimmed.startsWith("# ")) {
                appendInline(out, trimmed.substring(2));
                out.setSpan(new StyleSpan(Typeface.BOLD), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(HEADING_FG), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(1.18f), lineStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                int indent = line.indexOf(trimmed.charAt(0));
                if (indent > 0) out.append("  ");
                out.append("• ");
                appendInline(out, trimmed.substring(2));
            } else {
                appendInline(out, line);
            }

            if (i < lines.length - 1) {
                out.append("\n");
            }
        }

        if (inCodeBlock && codeStart >= 0 && out.length() > codeStart) {
            out.setSpan(new TypefaceSpan("monospace"), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new ForegroundColorSpan(CODE_FG), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(CODE_BG), codeStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        return out;
    }

    private static void appendInline(SpannableStringBuilder out, String text) {
        Matcher m = INLINE_PATTERN.matcher(text);
        int lastEnd = 0;
        while (m.find()) {
            if (m.start() > lastEnd) {
                out.append(text.substring(lastEnd, m.start()));
            }
            int spanStart = out.length();
            if (m.group(1) != null) {
                out.append(m.group(1));
                out.setSpan(new TypefaceSpan("monospace"), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(CODE_FG), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(CODE_BG), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(2) != null) {
                out.append(m.group(2));
                out.setSpan(new StyleSpan(Typeface.BOLD), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(3) != null) {
                out.append(m.group(3));
                out.setSpan(new StyleSpan(Typeface.BOLD), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(4) != null) {
                out.append(m.group(4));
                out.setSpan(new StyleSpan(Typeface.ITALIC), spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            lastEnd = m.end();
        }
        if (lastEnd < text.length()) {
            out.append(text.substring(lastEnd));
        }
    }
}
