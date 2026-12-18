package com.glowwrite.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.net.Uri;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.genai.common.DownloadCallback;
import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.common.GenAiException;
import com.google.mlkit.genai.prompt.Candidate;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.GenerateContentResponse;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.GenerativeModel;
import com.google.mlkit.genai.prompt.ImagePart;
import com.google.mlkit.genai.prompt.TextPart;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dual-engine 100% offline on-device writing & chat engine for AuraType AI:
 * 1. Gemini Nano (Google AICore, default ~2B system model).
 * 2. Gemma 4 / LiteRT-LM (`.litertlm` / `.task` imported into app storage).
 */
public class GeminiRewriteEngine {

    public static final String ENGINE_AICORE = "aicore";
    public static final String ENGINE_LITERT = "litert";

    private static final String PREFS_NAME = "auratype_ai_prefs";
    private static final String KEY_ACTIVE_ENGINE = "active_engine";
    private static final String KEY_LITERT_PATH = "litert_local_path";
    private static final String KEY_LITERT_NAME = "litert_name";
    private static final String KEY_LITERT_SIZE = "litert_size";
    private static final String KEY_LITERT_USE_GPU = "litert_use_gpu";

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

    public interface LiteRtCallback {
        void onDone(boolean ok, String message);
    }

    private final Context appContext;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private GenerativeModelFutures modelFutures;

    public GeminiRewriteEngine(Context context) {
        this.appContext = context.getApplicationContext();
    }

    private SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getActiveEngine() {
        String val = prefs().getString(KEY_ACTIVE_ENGINE, ENGINE_AICORE);
        return ENGINE_LITERT.equals(val) ? ENGINE_LITERT : ENGINE_AICORE;
    }

    public boolean isLiteRtSelected() {
        return ENGINE_LITERT.equals(getActiveEngine());
    }

    public void setActiveEngine(String engine) {
        String normalized = ENGINE_LITERT.equals(engine) ? ENGINE_LITERT : ENGINE_AICORE;
        prefs().edit().putString(KEY_ACTIVE_ENGINE, normalized).apply();
    }

    public boolean isLiteRtUseGpu() {
        return prefs().getBoolean(KEY_LITERT_USE_GPU, true);
    }

    public void setLiteRtUseGpu(boolean enabled) {
        prefs().edit().putBoolean(KEY_LITERT_USE_GPU, enabled).apply();
    }

    public String getActiveModelShortLabel() {
        if (isLiteRtSelected()) {
            return getLiteRtShortName();
        }
        return "Gemini Nano";
    }

    public String getLiteRtShortName() {
        String name = getLiteRtModelName();
        return deriveShortModelName(name, "Gemma 4");
    }

    public String getLiteRtModelName() {
        String p = resolveLiteRtModelPath();
        if (p.isEmpty()) return "";
        String savedName = prefs().getString(KEY_LITERT_NAME, "");
        if (savedName != null && !savedName.isEmpty()) return savedName;
        return new File(p).getName();
    }

    public long getLiteRtSizeBytes() {
        String p = resolveLiteRtModelPath();
        if (p.isEmpty()) return 0L;
        long saved = prefs().getLong(KEY_LITERT_SIZE, 0L);
        if (saved > 0L) return saved;
        return new File(p).length();
    }

    public boolean isLiteRtConfigured() {
        return !resolveLiteRtModelPath().isEmpty();
    }

    public boolean isLiteRtLoaded() {
        return LiteRtEngineBridge.isLoaded();
    }

    public String getLiteRtBackendLabel() {
        return LiteRtEngineBridge.getActiveBackendLabel();
    }

    /**
     * Checks imported private storage first, then optional app-specific external directory
     * (`Android/data/com.glowwrite.app/files/models/`) for any `.litertlm` or `.task` file.
     */
    private String resolveLiteRtModelPath() {
        String savedPath = prefs().getString(KEY_LITERT_PATH, "");
        if (savedPath != null && !savedPath.isEmpty()) {
            File f = new File(savedPath);
            if (f.exists() && f.isFile() && f.length() > 0L) {
                return f.getAbsolutePath();
            }
        }
        File extDir = appContext.getExternalFilesDir("models");
        if (extDir != null && extDir.exists() && extDir.isDirectory()) {
            File[] files = extDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f != null && f.isFile() && f.length() > 0L) {
                        String lower = f.getName().toLowerCase();
                        if (lower.endsWith(".litertlm") || lower.endsWith(".task")) {
                            return f.getAbsolutePath();
                        }
                    }
                }
            }
        }
        return "";
    }

    private File getPrivateSubdir(String folderName) {
        File dir = new File(appContext.getNoBackupFilesDir(), folderName);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private File getLiteRtModelsDir() {
        return getPrivateSubdir("litertlm_models");
    }

    private File getLiteRtCacheDir() {
        return getPrivateSubdir("litertlm_cache");
    }

    private void deleteDirContents(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }

    public void importLiteRtModel(Uri uri, String displayName, LiteRtCallback callback) {
        executor.execute(() -> {
            if (uri == null) {
                if (callback != null) callback.onDone(false, "No model file selected.");
                return;
            }
            LiteRtEngineBridge.unload();
            File dir = getLiteRtModelsDir();
            String ext = (displayName != null && displayName.toLowerCase().endsWith(".task"))
                    ? ".task"
                    : ".litertlm";
            deleteDirContents(dir);
            File destFile = new File(dir, "active_model" + ext);
            File tmpFile = new File(dir, "active_model.tmp");

            try (InputStream is = appContext.getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    throw new IllegalStateException("Could not read selected file.");
                }
                byte[] buf = new byte[1024 * 1024];
                int firstRead = is.read(buf);
                if (firstRead <= 0) {
                    throw new IllegalArgumentException("Selected file is empty.");
                }
                boolean isGguf = firstRead >= 4 && buf[0] == 'G' && buf[1] == 'G' && buf[2] == 'U' && buf[3] == 'F';
                if (isGguf) {
                    throw new IllegalArgumentException("Selected file is a .gguf file. AuraType uses .litertlm (Gemma 4 / LiteRT-LM) models.");
                }

                long totalCopied = 0L;
                try (FileOutputStream fos = new FileOutputStream(tmpFile, false)) {
                    fos.write(buf, 0, firstRead);
                    totalCopied += firstRead;
                    int read;
                    while ((read = is.read(buf)) != -1) {
                        fos.write(buf, 0, read);
                        totalCopied += read;
                    }
                    fos.flush();
                }

                if (destFile.exists()) destFile.delete();
                if (!tmpFile.renameTo(destFile)) {
                    throw new IllegalStateException("Could not save imported model in private storage.");
                }

                String finalName = (displayName != null && !displayName.trim().isEmpty())
                        ? displayName.trim()
                        : ("model" + ext);

                prefs().edit()
                        .putString(KEY_LITERT_PATH, destFile.getAbsolutePath())
                        .putString(KEY_LITERT_NAME, finalName)
                        .putLong(KEY_LITERT_SIZE, totalCopied)
                        .apply();

                if (callback != null) {
                    callback.onDone(true, "Imported " + deriveShortModelName(finalName, "Gemma 4") + " ready to switch!");
                }
            } catch (Throwable t) {
                if (tmpFile.exists()) tmpFile.delete();
                if (callback != null) {
                    callback.onDone(false, "Import failed: " + describeError(t));
                }
            }
        });
    }

    public void loadLiteRtModel(LiteRtCallback callback) {
        executor.execute(() -> {
            String err = ensureLiteRtLoadedSync();
            if (callback != null) {
                if (err.isEmpty()) {
                    callback.onDone(true, getLiteRtShortName() + " loaded (" + LiteRtEngineBridge.getActiveBackendLabel() + ")");
                } else {
                    callback.onDone(false, err);
                }
            }
        });
    }

    public void unloadLiteRtModel(LiteRtCallback callback) {
        LiteRtEngineBridge.cancel();
        executor.execute(() -> {
            LiteRtEngineBridge.unload();
            System.gc();
            if (callback != null) {
                callback.onDone(true, "Unloaded LiteRT-LM model from RAM.");
            }
        });
    }

    public void clearLiteRtModel(LiteRtCallback callback) {
        LiteRtEngineBridge.cancel();
        prefs().edit()
                .remove(KEY_LITERT_PATH)
                .remove(KEY_LITERT_NAME)
                .remove(KEY_LITERT_SIZE)
                .putString(KEY_ACTIVE_ENGINE, ENGINE_AICORE)
                .apply();
        executor.execute(() -> {
            LiteRtEngineBridge.unload();
            deleteDirContents(getLiteRtModelsDir());
            deleteDirContents(getLiteRtCacheDir());
            System.gc();
            if (callback != null) {
                callback.onDone(true, "Cleared imported model. Switched back to Gemini Nano.");
            }
        });
    }

    private String ensureLiteRtLoadedSync() {
        String modelPath = resolveLiteRtModelPath();
        if (modelPath.isEmpty()) {
            return "No .litertlm model imported yet. Open Setup and import your Gemma 4 .litertlm file, or switch back to Gemini Nano.";
        }
        try {
            LiteRtEngineBridge.initialize(
                    modelPath,
                    getLiteRtCacheDir().getAbsolutePath(),
                    isLiteRtUseGpu()
            );
            return "";
        } catch (Throwable t) {
            return describeError(t);
        }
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

                String prompt = buildPrompt(trimmed, mode != null ? mode : Mode.SMART_FIX);

                if (isLiteRtSelected()) {
                    executeLiteRt(prompt, null, true, true, startMs, callback);
                    return;
                }

                executeAiCore(prompt, null, true, startMs, callback);
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            }
        });
    }

    public void chat(String userMessage, String recentHistory, RewriteCallback callback) {
        chatMultimodal(userMessage, recentHistory, null, callback);
    }

    public void chatMultimodal(String userMessage, String recentHistory, Bitmap imageBitmap, RewriteCallback callback) {
        final Bitmap safeBmp = prepareBitmapForAi(imageBitmap, 1024);
        executor.execute(() -> {
            long startMs = System.currentTimeMillis();
            try {
                String trimmed = userMessage != null ? userMessage.trim() : "";
                if (trimmed.isEmpty() && safeBmp == null) {
                    if (callback != null) callback.onResult(false, "", "Type a message or attach an image/PDF first.", 0L);
                    return;
                }
                if (trimmed.isEmpty()) {
                    trimmed = "Understand this attached image or document and explain all important details clearly.";
                }

                String engineName = isLiteRtSelected() ? getLiteRtShortName() : "Google Gemini Nano";
                String prompt = "You are AuraType, a helpful, concise, smart offline assistant running on-device via " + engineName + ".\n"
                        + "Answer clearly and naturally. If the user writes in Hinglish or asks for writing/document help, respond helpfully."
                        + (recentHistory != null && !recentHistory.isEmpty()
                            ? "\n\nRecent conversation:\n" + recentHistory
                            : "")
                        + "\n\nUser: " + trimmed
                        + "\nAssistant:";

                if (isLiteRtSelected()) {
                    executeLiteRt(prompt, safeBmp, false, true, startMs, callback);
                    return;
                }

                executeAiCore(prompt, safeBmp, false, startMs, callback);
            } catch (Throwable t) {
                if (safeBmp != null && !safeBmp.isRecycled()) {
                    safeBmp.recycle();
                }
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            }
        });
    }

    private void executeAiCore(
            String prompt,
            Bitmap imageBitmap,
            boolean cleanOutput,
            long startMs,
            RewriteCallback callback
    ) throws Exception {
        try {
            GenerativeModelFutures futures = getOrCreateModel();
            int status = futures.checkStatus().get();
            if (status != FeatureStatus.AVAILABLE) {
                if (callback != null) {
                    callback.onResult(
                            false,
                            "",
                            "Gemini Nano status: " + mapStatus(status) + ". Open AuraType AI to prepare it or switch to Gemma 4.",
                            System.currentTimeMillis() - startMs
                    );
                }
                return;
            }

            boolean usedMultimodal = imageBitmap != null && !imageBitmap.isRecycled();
            StringBuilder streamed = new StringBuilder();
            GenerateContentResponse response = null;

            if (usedMultimodal) {
                try {
                    GenerateContentRequest req = new GenerateContentRequest.Builder(
                            new ImagePart(imageBitmap),
                            new TextPart(prompt)
                    ).build();
                    response = futures.generateContent(req, chunk -> {
                        if (chunk != null && callback != null) {
                            streamed.append(chunk);
                            String text = streamed.toString();
                            callback.onChunk(cleanOutput ? cleanModelOutput(text) : text.trim());
                        }
                    }).get();
                } catch (Throwable multimodalErr) {
                    if (callback != null) {
                        callback.onResult(
                                false,
                                "",
                                "Gemini Nano image input is not supported on this device (" + describeError(multimodalErr) + "). Switch to Gemma 4 for image/PDF vision.",
                                System.currentTimeMillis() - startMs
                        );
                    }
                    return;
                }
            } else {
                ListenableFuture<GenerateContentResponse> future = futures.generateContent(
                        prompt,
                        chunk -> {
                            if (chunk != null && callback != null) {
                                streamed.append(chunk);
                                String text = streamed.toString();
                                callback.onChunk(cleanOutput ? cleanModelOutput(text) : text.trim());
                            }
                        }
                );
                response = future.get();
            }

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

            String cleaned = cleanOutput ? cleanModelOutput(resultText) : resultText.trim();
            if (cleaned.isEmpty()) {
                if (callback != null) {
                    callback.onResult(false, "", "Gemini Nano returned empty text.", elapsed);
                }
                return;
            }

            if (callback != null) {
                callback.onResult(true, cleaned, usedMultimodal ? "Gemini Nano · Vision" : "Gemini Nano · NPU", elapsed);
            }
        } finally {
            if (imageBitmap != null && !imageBitmap.isRecycled()) {
                imageBitmap.recycle();
            }
        }
    }

    private void executeLiteRt(
            String prompt,
            Bitmap imageBitmap,
            boolean cleanOutput,
            boolean disableThinking,
            long startMs,
            RewriteCallback callback
    ) {
        Bitmap scaledInput = null;
        try {
            if (!LiteRtEngineBridge.isLoaded()) {
                if (callback != null) {
                    callback.onChunk("Loading " + getLiteRtShortName() + " into RAM...");
                }
                String loadErr = ensureLiteRtLoadedSync();
                if (!loadErr.isEmpty()) {
                    if (callback != null) {
                        callback.onResult(false, "", loadErr, System.currentTimeMillis() - startMs);
                    }
                    return;
                }
            }

            boolean usedVision = false;
            if (imageBitmap != null && !imageBitmap.isRecycled()) {
                if (!LiteRtEngineBridge.isVisionSupported()) {
                    if (callback != null) {
                        callback.onResult(
                                false,
                                "",
                                getLiteRtShortName() + " loaded in text-only mode (vision backend unavailable on this device).",
                                System.currentTimeMillis() - startMs
                        );
                    }
                    return;
                }
                scaledInput = prepareBitmapForAi(imageBitmap, 896);
                usedVision = scaledInput != null;
                if (usedVision && callback != null) {
                    callback.onChunk("Reading image with " + getLiteRtShortName() + " Vision...");
                }
            }

            final long[] lastEmit = {0L};
            String rawResult = LiteRtEngineBridge.generate(prompt, scaledInput, disableThinking, (chunk, accumulated) -> {
                long now = System.currentTimeMillis();
                if (callback != null && now - lastEmit[0] >= 65L) {
                    lastEmit[0] = now;
                    callback.onChunk(cleanOutput ? cleanModelOutput(accumulated) : stripThoughtTags(accumulated).trim());
                }
            });

            long elapsed = System.currentTimeMillis() - startMs;
            String cleaned = cleanOutput ? cleanModelOutput(rawResult) : stripThoughtTags(rawResult).trim();
            if (cleaned.isEmpty()) {
                if (callback != null) {
                    callback.onResult(false, "", getLiteRtShortName() + " returned empty text.", elapsed);
                }
                return;
            }

            String backend = LiteRtEngineBridge.getActiveBackendLabel();
            String info = getLiteRtShortName()
                    + (usedVision ? " · Vision" : "")
                    + (backend.isEmpty() ? "" : " · " + backend);
            if (callback != null) {
                callback.onResult(true, cleaned, info, elapsed);
            }
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            if (callback != null) {
                callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
            }
        } finally {
            if (scaledInput != null && !scaledInput.isRecycled()) {
                scaledInput.recycle();
            }
            if (imageBitmap != null && !imageBitmap.isRecycled()) {
                imageBitmap.recycle();
            }
        }
    }

    private static Bitmap prepareBitmapForAi(Bitmap src, int maxDim) {
        if (src == null || src.isRecycled()) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return null;

        float scale = Math.min(1.0f, (float) maxDim / Math.max(w, h));
        int targetW = Math.max(1, Math.round(w * scale));
        int targetH = Math.max(1, Math.round(h * scale));

        Bitmap clean = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(clean);
        canvas.drawBitmap(src, null, new Rect(0, 0, targetW, targetH), null);
        return clean;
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

    private String stripThoughtTags(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("(?is)<\\|?thought\\|?>[\\s\\S]*?<\\|?/?thought\\|?>", "");
        s = s.replaceAll("(?is)<\\|channel>thought[\\s\\S]*?<channel\\|>", "");
        return s;
    }

    private String cleanModelOutput(String raw) {
        String s = stripThoughtTags(raw).trim();
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() > 2) {
            s = s.substring(1, s.length() - 1).trim();
        }
        s = s.replaceFirst("^(?i)(rewritten message|output|reply|english|hinglish)\\s*:\\s*", "");
        return s.trim();
    }

    private static String deriveShortModelName(String fileName, String fallback) {
        if (fileName == null || fileName.trim().isEmpty()) return fallback;
        String base = fileName.trim();
        base = base.replaceAll("(?i)\\.(litertlm|task|bin)$", "");
        base = base.replaceAll("(?i)([._-](instruct|chat|it|int4|int8|fp16|f16|f32|q[0-9]_[a-z0-9_]+|web|litert|ekv[0-9]+))+$", "");
        base = base.replaceAll("(?i)^gemma", "Gemma");
        base = base.replace('_', ' ').replace('-', ' ').replaceAll("\\s+", " ").trim();
        if (base.isEmpty()) return fallback;
        return base.length() > 20 ? base.substring(0, 20).trim() : base;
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
