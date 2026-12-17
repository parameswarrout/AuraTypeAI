package com.glowwrite.app;

import android.content.Context;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.prompt.Candidate;
import com.google.mlkit.genai.prompt.GenerateContentResponse;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.GenerativeModel;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fully offline on-device Gemini Nano (Google AICore) writing assistant.
 * Handles grammar correction, Hinglish-to-English conversion, tone rewrites, and translation.
 */
public class GeminiRewriteEngine {

    public enum Mode {
        SMART_FIX("Fix & Hinglish"),
        CASUAL("Casual"),
        POLITE("Polite"),
        SHORT("Short"),
        HINGLISH("To Hinglish");

        public final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    public interface StatusCallback {
        void onStatus(int featureStatus, String statusLabel, String error);
    }

    public interface DownloadListener {
        void onProgress(String message);
        void onDone(boolean ok, String message);
    }

    public interface RewriteCallback {
        void onChunk(String partialText);
        void onResult(boolean ok, String rewrittenText, String errorOrInfo, long elapsedMs);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private GenerativeModelFutures modelFutures;

    public GeminiRewriteEngine(Context context) {
        context.getApplicationContext();
    }

    private synchronized GenerativeModelFutures getOrCreateModel() {
        if (modelFutures == null) {
            GenerativeModel client = Generation.INSTANCE.getClient();
            modelFutures = GenerativeModelFutures.from(client);
        }
        return modelFutures;
    }

    public void checkStatus(StatusCallback callback) {
        executor.execute(() -> {
            try {
                int status = getOrCreateModel().checkStatus().get();
                if (callback != null) {
                    callback.onStatus(status, mapStatus(status), "");
                }
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onStatus(FeatureStatus.UNAVAILABLE, "UNAVAILABLE", describeError(cause));
                }
            }
        });
    }

    public void prepareModel(DownloadListener listener) {
        executor.execute(() -> {
            try {
                getOrCreateModel().download(new DownloadCallback() {
                    private long totalBytes = 0L;

                    @Override
                    public void onDownloadStarted(long bytesToDownload) {
                        totalBytes = bytesToDownload;
                        if (listener != null) {
                            listener.onProgress("Downloading Gemini Nano model...");
                        }
                    }

                    @Override
                    public void onDownloadProgress(long totalBytesDownloaded) {
                        if (listener != null && totalBytes > 0) {
                            long pct = Math.min(100, (totalBytesDownloaded * 100L) / totalBytes);
                            listener.onProgress("Preparing Gemini Nano (" + pct + "%)...");
                        }
                    }

                    @Override
                    public void onDownloadCompleted() {
                        if (listener != null) {
                            listener.onDone(true, "Gemini Nano ready on device!");
                        }
                    }

                    @Override
                    public void onDownloadFailed(GenAiException e) {
                        if (listener != null) {
                            listener.onDone(false, describeError(e));
                        }
                    }
                });
            } catch (Throwable t) {
                if (listener != null) {
                    listener.onDone(false, describeError(t));
                }
            }
        });
    }

    public void rewrite(String inputText, Mode mode, RewriteCallback callback) {
        executor.execute(() -> {
            long startMs = System.currentTimeMillis();
            try {
                String trimmed = inputText != null ? inputText.trim() : "";
                if (trimmed.isEmpty()) {
                    if (callback != null) {
                        callback.onResult(false, "", "Type a few words in the message box first.", 0L);
                    }
                    return;
                }

                GenerativeModelFutures futures = getOrCreateModel();
                int status = futures.checkStatus().get();
                if (status != FeatureStatus.AVAILABLE) {
                    if (callback != null) {
                        callback.onResult(
                                false,
                                "",
                                "Gemini Nano status: " + mapStatus(status) + ". Open AuraType AI to prepare it.",
                                System.currentTimeMillis() - startMs
                        );
                    }
                    return;
                }

                String prompt = buildPrompt(trimmed, mode != null ? mode : Mode.SMART_FIX);
                StringBuilder streamed = new StringBuilder();
                ListenableFuture<GenerateContentResponse> future = futures.generateContent(
                        prompt,
                        chunk -> {
                            if (chunk != null && callback != null) {
                                streamed.append(chunk);
                                callback.onChunk(cleanModelOutput(streamed.toString()));
                            }
                        }
                );

                GenerateContentResponse response = future.get();
                long elapsed = System.currentTimeMillis() - startMs;

                String resultText = "";
                if (response != null) {
                    List<Candidate> cands = response.getCandidates();
                    if (cands != null && !cands.isEmpty() && cands.get(0).getText() != null) {
                        resultText = cands.get(0).getText();
                    }
                }
                if (resultText.isEmpty() && streamed.length() > 0) {
                    resultText = streamed.toString();
                }

                String cleaned = cleanModelOutput(resultText);
                if (cleaned.isEmpty()) {
                    if (callback != null) {
                        callback.onResult(false, "", "Gemini Nano returned empty text.", elapsed);
                    }
                    return;
                }

                if (callback != null) {
                    callback.onResult(true, cleaned, "", elapsed);
                }
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            }
        });
    }

    public void chat(String userMessage, String recentHistory, RewriteCallback callback) {
        executor.execute(() -> {
            long startMs = System.currentTimeMillis();
            try {
                String trimmed = userMessage != null ? userMessage.trim() : "";
                if (trimmed.isEmpty()) {
                    if (callback != null) callback.onResult(false, "", "Type a message first.", 0L);
                    return;
                }

                GenerativeModelFutures futures = getOrCreateModel();
                int status = futures.checkStatus().get();
                if (status != FeatureStatus.AVAILABLE) {
                    if (callback != null) {
                        callback.onResult(
                                false,
                                "",
                                "Gemini Nano status: " + mapStatus(status) + ". Tap Prepare above.",
                                System.currentTimeMillis() - startMs
                        );
                    }
                    return;
                }

                String prompt = "You are AuraType, a helpful, concise, smart offline assistant running on-device via Google Gemini Nano.\n"
                        + "Answer clearly and naturally. If the user writes in Hinglish or asks for writing help, respond helpfully."
                        + (recentHistory != null && !recentHistory.isEmpty()
                            ? "\n\nRecent conversation:\n" + recentHistory
                            : "")
                        + "\n\nUser: " + trimmed
                        + "\nAssistant:";

                StringBuilder streamed = new StringBuilder();
                GenerateContentResponse response = futures.generateContent(
                        prompt,
                        chunk -> {
                            if (chunk != null && callback != null) {
                                streamed.append(chunk);
                                callback.onChunk(streamed.toString().trim());
                            }
                        }
                ).get();

                long elapsed = System.currentTimeMillis() - startMs;
                String resultText = "";
                if (response != null) {
                    List<Candidate> cands = response.getCandidates();
                    if (cands != null && !cands.isEmpty() && cands.get(0).getText() != null) {
                        resultText = cands.get(0).getText();
                    }
                }
                if (resultText.isEmpty() && streamed.length() > 0) {
                    resultText = streamed.toString();
                }

                String cleaned = resultText.trim();
                if (cleaned.isEmpty()) {
                    if (callback != null) callback.onResult(false, "", "Gemini Nano returned an empty reply.", elapsed);
                    return;
                }
                if (callback != null) callback.onResult(true, cleaned, "", elapsed);
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            }
        });
    }

    private String buildPrompt(String message, Mode mode) {
        String instruction;
        switch (mode) {
            case CASUAL:
                instruction = "Rewrite the message below into warm, natural, friendly everyday English (suitable for WhatsApp/chat). "
                        + "Fix grammar/spelling AND translate any Hinglish/Hindi words naturally into smooth English.";
                break;
            case POLITE:
                instruction = "Rewrite the message below into clear, polite, respectful English (suitable for boss, client, or senior). "
                        + "Fix grammar/spelling AND translate any Hinglish/Hindi words smoothly.";
                break;
            case SHORT:
                instruction = "Fix grammar/spelling and rewrite the message below into a short, crisp, natural English message. "
                        + "Convert any Hinglish/Hindi phrases into concise English.";
                break;
            case HINGLISH:
                instruction = "Rewrite or translate the message below into natural, friendly Indian Hinglish (Romanized Hindi + everyday English as people text in India).";
                break;
            case SMART_FIX:
            default:
                instruction = "Fix all grammar, spelling, and sentence structure errors in the message below so it sounds like natural, fluent English. "
                        + "If it contains Hinglish, Hindi, or broken phrasing, convert it into clean, accurate English while keeping the original intent and tone.";
                break;
        }
        return instruction
                + "\nRules: Return ONLY the final rewritten message text. Do NOT add quotes, labels, bullet points, or explanations.\n\n"
                + "Message:\n" + message;
    }

    private String cleanModelOutput(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() > 2) {
            s = s.substring(1, s.length() - 1).trim();
        }
        s = s.replaceFirst("^(?i)(rewritten message|output|reply|english|hinglish)\\s*:\\s*", "");
        return s.trim();
    }

    private String mapStatus(int status) {
        switch (status) {
            case FeatureStatus.AVAILABLE:
                return "AVAILABLE";
            case FeatureStatus.DOWNLOADABLE:
                return "DOWNLOADABLE";
            case FeatureStatus.DOWNLOADING:
                return "DOWNLOADING";
            default:
                return "UNAVAILABLE";
        }
    }

    private String describeError(Throwable t) {
        if (t instanceof GenAiException) {
            GenAiException g = (GenAiException) t;
            return "AICore err=" + g.getAiCoreErrorCode() + " (" + g.getMessage() + ")";
        }
        return t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "");
    }

    public void shutdown() {
        executor.shutdown();
    }
}
