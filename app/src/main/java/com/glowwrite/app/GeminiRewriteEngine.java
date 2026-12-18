package com.glowwrite.app;

import android.content.ComponentCallbacks2;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dual-engine 100% offline on-device writing & chat engine for AuraType AI:
 * 1. Gemini Nano (Google AICore, default ~2B system model).
 * 2. Gemma 4 / LiteRT-LM (`.litertlm` / `.task` imported into app storage)
 *    with persistent KV-cached multi-turn chat, multi-image vision, Deep Thinking toggle,
 *    clean cancellation, and RAM auto-unload.
 */
public class GeminiRewriteEngine {

    public static final String ENGINE_AICORE = "aicore";
    public static final String ENGINE_LITERT = "litert";
    public static final String GEMMA4_DOWNLOAD_URL = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/tree/main";

    private static final String PREFS_NAME = "auratype_ai_prefs";
    private static final String KEY_ACTIVE_ENGINE = "active_engine";
    private static final String KEY_LITERT_PATH = "litert_local_path";
    private static final String KEY_LITERT_NAME = "litert_name";
    private static final String KEY_LITERT_SIZE = "litert_size";
    private static final String KEY_LITERT_USE_GPU = "litert_use_gpu";
    private static final String KEY_LITERT_THINKING = "litert_thinking";
    private static final String KEY_LITERT_AUTO_UNLOAD = "litert_auto_unload";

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
    private final AtomicLong requestSeq = new AtomicLong(0L);
    private volatile ListenableFuture<GenerateContentResponse> activeAiCoreFuture;
    private GenerativeModelFutures modelFutures;

    public GeminiRewriteEngine(Context context) {
        this.appContext = context.getApplicationContext();
        LiteRtEngineBridge.setAutoUnloadEnabled(isAutoUnloadEnabled());
        ensureExternalModelsDirExists();
    }

    public File ensureExternalModelsDirExists() {
        File extDir = appContext.getExternalFilesDir("models");
        if (extDir != null && !extDir.exists()) {
            extDir.mkdirs();
        }
        return extDir;
    }

    public String getExternalModelsDisplayPath() {
        return "Android/data/" + appContext.getPackageName() + "/files/models/";
    }

    public boolean scanForLiteRtModel() {
        ensureExternalModelsDirExists();
        String path = resolveLiteRtModelPath();
        if (path.isEmpty()) return false;
        File f = new File(path);
        prefs().edit()
                .putString(KEY_LITERT_PATH, f.getAbsolutePath())
                .putString(KEY_LITERT_NAME, f.getName())
                .putLong(KEY_LITERT_SIZE, f.length())
                .apply();
        return true;
    }

    public static final class ModelFileInfo {
        public final String path;
        public final String fileName;
        public final String shortName;
        public final long sizeBytes;
        public final boolean readable;

        public ModelFileInfo(String path, String fileName, String shortName, long sizeBytes, boolean readable) {
            this.path = path;
            this.fileName = fileName;
            this.shortName = shortName;
            this.sizeBytes = sizeBytes;
            this.readable = readable;
        }
    }

    public List<ModelFileInfo> listAvailableLiteRtModels() {
        Map<String, ModelFileInfo> unique = new LinkedHashMap<>();
        File[] dirs = new File[]{appContext.getExternalFilesDir("models"), getLiteRtModelsDir()};
        for (File dir : dirs) {
            if (dir == null || !dir.exists() || !dir.isDirectory()) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f == null || !f.isFile() || f.length() <= 0L) continue;
                String lower = f.getName().toLowerCase(Locale.US);
                if (!lower.endsWith(".litertlm") && !lower.endsWith(".task")) continue;
                String key;
                try {
                    key = f.getCanonicalPath();
                } catch (Throwable ignored) {
                    key = f.getAbsolutePath();
                }
                if (!unique.containsKey(key)) {
                    unique.put(key, new ModelFileInfo(
                            f.getAbsolutePath(),
                            f.getName(),
                            deriveShortModelName(f.getName(), "Gemma 4"),
                            f.length(),
                            f.canRead()
                    ));
                }
            }
        }
        List<ModelFileInfo> list = new ArrayList<>(unique.values());
        Collections.sort(list, Comparator.comparing(m -> m.fileName.toLowerCase(Locale.US)));
        return list;
    }

    public boolean selectLiteRtModel(String path) {
        if (path == null || path.trim().isEmpty()) return false;
        File f = new File(path);
        if (!f.exists() || !f.isFile() || f.length() <= 0L) return false;
        String currentLoaded = LiteRtEngineBridge.getLoadedModelPath();
        if (!currentLoaded.isEmpty() && !currentLoaded.equals(f.getAbsolutePath())) {
            cancelCurrent();
            LiteRtEngineBridge.unload();
        }
        prefs().edit()
                .putString(KEY_LITERT_PATH, f.getAbsolutePath())
                .putString(KEY_LITERT_NAME, f.getName())
                .putLong(KEY_LITERT_SIZE, f.length())
                .putString(KEY_ACTIVE_ENGINE, ENGINE_LITERT)
                .apply();
        LiteRtEngineBridge.resetChatSession();
        return true;
    }

    public boolean isAiCorePackageDisabled() {
        try {
            android.content.pm.ApplicationInfo info = appContext.getPackageManager()
                    .getApplicationInfo("com.google.android.aicore", 0);
            return info != null && !info.enabled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isAiCoreBindingError(String err) {
        if (err == null) return false;
        return err.contains("601") || err.contains("BINDING_FAILURE");
    }

    public String getActiveLiteRtPath() {
        return resolveLiteRtModelPath();
    }

    public double getLastTokensPerSec() {
        return LiteRtEngineBridge.getLastTokensPerSec();
    }

    public boolean isLiteRtModelReadable() {
        String path = resolveLiteRtModelPath();
        if (path.isEmpty()) return false;
        File f = new File(path);
        return f.exists() && f.isFile() && f.canRead();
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
        LiteRtEngineBridge.resetChatSession();
    }

    public boolean isLiteRtUseGpu() {
        return prefs().getBoolean(KEY_LITERT_USE_GPU, true);
    }

    public void setLiteRtUseGpu(boolean enabled) {
        prefs().edit().putBoolean(KEY_LITERT_USE_GPU, enabled).apply();
    }

    public boolean isLiteRtThinkingEnabled() {
        return prefs().getBoolean(KEY_LITERT_THINKING, false);
    }

    public void setLiteRtThinkingEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_LITERT_THINKING, enabled).apply();
    }

    public boolean isAutoUnloadEnabled() {
        return prefs().getBoolean(KEY_LITERT_AUTO_UNLOAD, true);
    }

    public void setAutoUnloadEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_LITERT_AUTO_UNLOAD, enabled).apply();
        LiteRtEngineBridge.setAutoUnloadEnabled(enabled);
    }

    public void resetChatSession() {
        LiteRtEngineBridge.resetChatSession();
    }

    public void cancelCurrent() {
        requestSeq.incrementAndGet();
        LiteRtEngineBridge.cancel();
        ListenableFuture<GenerateContentResponse> fut = activeAiCoreFuture;
        if (fut != null) {
            try {
                fut.cancel(true);
            } catch (Throwable ignored) {
            }
            activeAiCoreFuture = null;
        }
    }

    public void onTrimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
                || (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)) {
            LiteRtEngineBridge.unloadIfIdle();
        }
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
            File extDir = ensureExternalModelsDirExists();
            File dir = (extDir != null && extDir.exists() && extDir.canWrite()) ? extDir : getLiteRtModelsDir();
            String safeBase = (displayName != null && !displayName.trim().isEmpty())
                    ? displayName.trim().replaceAll("[^a-zA-Z0-9._-]", "_")
                    : "gemma-4-E4B-it.litertlm";
            if (!safeBase.toLowerCase().endsWith(".litertlm") && !safeBase.toLowerCase().endsWith(".task")) {
                safeBase = safeBase + ".litertlm";
            }
            File destFile = new File(dir, safeBase);
            File tmpFile = new File(dir, safeBase + ".tmp");
            if (tmpFile.exists()) tmpFile.delete();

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
                    throw new IllegalStateException("Could not save model into AuraType models folder.");
                }

                String finalName = (displayName != null && !displayName.trim().isEmpty())
                        ? displayName.trim()
                        : safeBase;

                prefs().edit()
                        .putString(KEY_LITERT_PATH, destFile.getAbsolutePath())
                        .putString(KEY_LITERT_NAME, finalName)
                        .putLong(KEY_LITERT_SIZE, totalCopied)
                        .putString(KEY_ACTIVE_ENGINE, ENGINE_LITERT)
                        .apply();

                if (callback != null) {
                    callback.onDone(true, deriveShortModelName(finalName, "Gemma 4") + " saved in AuraType data and activated!");
                }
            } catch (Throwable t) {
                if (tmpFile.exists()) tmpFile.delete();
                if (callback != null) {
                    callback.onDone(false, "Could not add model: " + describeError(t));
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
        cancelCurrent();
        executor.execute(() -> {
            LiteRtEngineBridge.unload();
            System.gc();
            if (callback != null) {
                callback.onDone(true, "Unloaded LiteRT-LM model from RAM.");
            }
        });
    }

    public void clearLiteRtModel(LiteRtCallback callback) {
        cancelCurrent();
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
            File extDir = appContext.getExternalFilesDir("models");
            if (extDir != null && extDir.exists()) {
                deleteDirContents(extDir);
            }
            System.gc();
            if (callback != null) {
                callback.onDone(true, "Removed local Gemma 4 model. Switched back to Gemini Nano.");
            }
        });
    }

    private String ensureLiteRtLoadedSync() {
        String modelPath = resolveLiteRtModelPath();
        if (modelPath.isEmpty()) {
            return "Gemma 4 model not downloaded yet. Open Models & Orb to download gemma-4-E4B-it.litertlm into " + getExternalModelsDisplayPath();
        }
        File f = new File(modelPath);
        if (!f.canRead()) {
            return "Cannot read model file (" + f.getName() + "): permission denied. Open Models & Orb and select the downloaded file to place it cleanly in AuraType data.";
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
        String trimmed = inputText != null ? inputText.trim() : "";
        if (trimmed.isEmpty()) {
            if (callback != null) {
                callback.onResult(false, "", "Type a few words in the message box first.", 0L);
            }
            return;
        }
        String prompt = buildPrompt(trimmed, mode != null ? mode : Mode.SMART_FIX);
        runOneShotPrompt(prompt, true, callback);
    }

    public void rewriteWithInstruction(String inputText, String customInstruction, RewriteCallback callback) {
        String trimmed = inputText != null ? inputText.trim() : "";
        String instr = customInstruction != null ? customInstruction.trim() : "";
        if (trimmed.isEmpty() && instr.isEmpty()) {
            if (callback != null) {
                callback.onResult(false, "", "Enter text or an instruction first.", 0L);
            }
            return;
        }
        String prompt;
        if (trimmed.isEmpty()) {
            prompt = instr
                    + "\nRules: Return ONLY the final message text ready to send. Do NOT add quotes, labels, or explanations.";
        } else {
            prompt = "Follow this instruction for the message below: " + instr
                    + "\nRules: Return ONLY the final rewritten message text. Do NOT add quotes, labels, or explanations.\n\n"
                    + "Message:\n" + trimmed;
        }
        runOneShotPrompt(prompt, true, callback);
    }

    public void analyzeScreen(Bitmap screenshot, String userPrompt, RewriteCallback callback) {
        if (screenshot == null || screenshot.isRecycled()) {
            if (callback != null) {
                callback.onResult(false, "", "No screen capture available.", 0L);
            }
            return;
        }
        final boolean useLiteRt = isLiteRtSelected();
        final Bitmap prepared = prepareBitmapForAi(screenshot, useLiteRt ? 896 : 1024);
        final String prompt = (userPrompt != null && !userPrompt.trim().isEmpty())
                ? userPrompt.trim()
                : "Explain what is shown on this screen clearly and concisely, or summarize the key points.";
        cancelCurrent();
        final long reqId = requestSeq.get();
        executor.execute(() -> {
            if (reqId != requestSeq.get()) {
                if (prepared != null && !prepared.isRecycled()) prepared.recycle();
                return;
            }
            long startMs = System.currentTimeMillis();
            try {
                if (useLiteRt) {
                    List<Bitmap> imgs = prepared != null ? Collections.singletonList(prepared) : Collections.emptyList();
                    executeLiteRtOneShot(reqId, prompt, imgs, false, false, startMs, callback);
                } else {
                    executeAiCore(reqId, prompt, prepared, false, startMs, callback);
                }
            } catch (Throwable t) {
                if (reqId != requestSeq.get()) return;
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            } finally {
                if (prepared != null && !prepared.isRecycled()) prepared.recycle();
            }
        });
    }

    public void suggestReplies(String conversationContext, RewriteCallback callback) {
        String ctx = conversationContext != null ? conversationContext.trim() : "";
        if (ctx.isEmpty()) {
            if (callback != null) {
                callback.onResult(false, "", "No recent chat messages visible to reply to.", 0L);
            }
            return;
        }
        String prompt = "Based on the recent chat messages below, write 3 short, natural reply options the user can send right now. "
                + "Match the language/style (English or Hinglish) of the chat.\n"
                + "Rules: Return EXACTLY 3 lines, one reply per line. No numbering, no bullets, no quotes, no extra commentary.\n\n"
                + "Recent messages:\n" + ctx;
        runOneShotPrompt(prompt, false, callback);
    }

    private void runOneShotPrompt(String prompt, boolean cleanOutput, RewriteCallback callback) {
        cancelCurrent();
        final long reqId = requestSeq.get();
        executor.execute(() -> {
            if (reqId != requestSeq.get()) return;
            long startMs = System.currentTimeMillis();
            try {
                if (isLiteRtSelected()) {
                    executeLiteRtOneShot(reqId, prompt, null, cleanOutput, false, startMs, callback);
                } else {
                    executeAiCore(reqId, prompt, null, cleanOutput, startMs, callback);
                }
            } catch (Throwable t) {
                if (reqId != requestSeq.get()) return;
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            }
        });
    }

    public void chat(String userMessage, String recentHistory, RewriteCallback callback) {
        chatMultimodal(userMessage, recentHistory, (List<Bitmap>) null, callback);
    }

    public void chatMultimodal(String userMessage, String recentHistory, Bitmap imageBitmap, RewriteCallback callback) {
        List<Bitmap> list = imageBitmap != null ? Collections.singletonList(imageBitmap) : null;
        chatMultimodal(userMessage, recentHistory, list, callback);
    }

    public void chatMultimodal(String userMessage, String recentHistory, List<Bitmap> images, RewriteCallback callback) {
        final boolean useLiteRt = isLiteRtSelected();
        final int targetDim = useLiteRt ? 896 : 1024;
        final List<Bitmap> preparedImages = new ArrayList<>();
        if (images != null) {
            int limit = useLiteRt ? LiteRtEngineBridge.MAX_IMAGES_PER_TURN : 1;
            for (Bitmap src : images) {
                if (preparedImages.size() >= limit) break;
                Bitmap clean = prepareBitmapForAi(src, targetDim);
                if (clean != null) preparedImages.add(clean);
            }
        }

        cancelCurrent();
        final long reqId = requestSeq.get();

        executor.execute(() -> {
            if (reqId != requestSeq.get()) {
                recycleBitmaps(preparedImages);
                return;
            }
            long startMs = System.currentTimeMillis();
            try {
                String trimmed = userMessage != null ? userMessage.trim() : "";
                if (trimmed.isEmpty() && preparedImages.isEmpty()) {
                    if (callback != null) {
                        callback.onResult(false, "", "Type a message or attach an image/PDF first.", 0L);
                    }
                    return;
                }
                if (trimmed.isEmpty()) {
                    trimmed = "Understand this attached image or document and explain all important details clearly.";
                }

                String engineName = useLiteRt ? getLiteRtShortName() : "Google Gemini Nano";
                String systemPrompt = "You are AuraType, a helpful, concise, smart offline assistant running on-device via " + engineName + ". "
                        + "Answer clearly and naturally using clean formatting when helpful. "
                        + "If the user writes in Hinglish or asks for writing/document help, respond helpfully.";

                if (useLiteRt) {
                    executeLiteRtChat(
                            reqId,
                            systemPrompt,
                            trimmed,
                            recentHistory,
                            preparedImages,
                            isLiteRtThinkingEnabled(),
                            startMs,
                            callback
                    );
                    return;
                }

                String aiCorePrompt = systemPrompt
                        + (recentHistory != null && !recentHistory.isEmpty()
                            ? "\n\nRecent conversation:\n" + recentHistory
                            : "")
                        + "\n\nUser: " + trimmed
                        + "\nAssistant:";

                Bitmap firstImg = preparedImages.isEmpty() ? null : preparedImages.get(0);
                executeAiCore(reqId, aiCorePrompt, firstImg, false, startMs, callback);
            } catch (Throwable t) {
                if (reqId != requestSeq.get()) return;
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                if (callback != null) {
                    callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
                }
            } finally {
                recycleBitmaps(preparedImages);
            }
        });
    }

    private void executeAiCore(
            long reqId,
            String prompt,
            Bitmap imageBitmap,
            boolean cleanOutput,
            long startMs,
            RewriteCallback callback
    ) throws Exception {
        GenerativeModelFutures futures = getOrCreateModel();
        int status = futures.checkStatus().get();
        if (reqId != requestSeq.get()) return;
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
        GenerateContentResponse response;

        if (usedMultimodal) {
            try {
                GenerateContentRequest req = new GenerateContentRequest.Builder(
                        new ImagePart(imageBitmap),
                        new TextPart(prompt)
                ).build();
                ListenableFuture<GenerateContentResponse> fut = futures.generateContent(req, chunk -> {
                    if (reqId != requestSeq.get()) return;
                    if (chunk != null && callback != null) {
                        streamed.append(chunk);
                        String text = streamed.toString();
                        callback.onChunk(cleanOutput ? cleanModelOutput(text) : text.trim());
                    }
                });
                activeAiCoreFuture = fut;
                response = fut.get();
            } catch (CancellationException | InterruptedException cancelled) {
                if (reqId == requestSeq.get() && callback != null) {
                    callback.onResult(false, "", "Stopped.", System.currentTimeMillis() - startMs);
                }
                return;
            } catch (Throwable multimodalErr) {
                if (reqId != requestSeq.get()) return;
                if (callback != null) {
                    callback.onResult(
                            false,
                            "",
                            "Gemini Nano image input is not supported on this device (" + describeError(multimodalErr) + "). Switch to Gemma 4 for image/PDF vision.",
                            System.currentTimeMillis() - startMs
                    );
                }
                return;
            } finally {
                activeAiCoreFuture = null;
            }
        } else {
            try {
                ListenableFuture<GenerateContentResponse> fut = futures.generateContent(
                        prompt,
                        chunk -> {
                            if (reqId != requestSeq.get()) return;
                            if (chunk != null && callback != null) {
                                streamed.append(chunk);
                                String text = streamed.toString();
                                callback.onChunk(cleanOutput ? cleanModelOutput(text) : text.trim());
                            }
                        }
                );
                activeAiCoreFuture = fut;
                response = fut.get();
            } catch (CancellationException | InterruptedException cancelled) {
                if (reqId == requestSeq.get() && callback != null) {
                    callback.onResult(false, "", "Stopped.", System.currentTimeMillis() - startMs);
                }
                return;
            } finally {
                activeAiCoreFuture = null;
            }
        }

        if (reqId != requestSeq.get()) return;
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
    }

    private void executeLiteRtOneShot(
            long reqId,
            String prompt,
            List<Bitmap> images,
            boolean cleanOutput,
            boolean enableThinking,
            long startMs,
            RewriteCallback callback
    ) {
        if (!prepareLiteRtForExecution(reqId, images, startMs, callback)) return;

        try {
            boolean usedVision = images != null && !images.isEmpty();
            final long[] lastEmit = {0L};
            String rawResult = LiteRtEngineBridge.generateOneShot(prompt, images, enableThinking, (chunk, accumulated, thinking) -> {
                if (reqId != requestSeq.get() || callback == null) return;
                long now = System.currentTimeMillis();
                if (now - lastEmit[0] >= 55L) {
                    lastEmit[0] = now;
                    if (thinking) {
                        callback.onChunk("Thinking deeply on " + getLiteRtShortName() + "...");
                    } else {
                        String display = cleanOutput ? cleanModelOutput(accumulated) : stripThoughtTags(accumulated).trim();
                        if (!display.isEmpty()) callback.onChunk(display);
                    }
                }
            });

            if (reqId != requestSeq.get()) return;
            deliverLiteRtSuccess(rawResult, cleanOutput, usedVision, enableThinking, startMs, callback);
        } catch (InterruptedException stopped) {
            if (reqId == requestSeq.get() && callback != null) {
                callback.onResult(false, "", "Stopped.", System.currentTimeMillis() - startMs);
            }
        } catch (Throwable t) {
            if (reqId != requestSeq.get()) return;
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            if (callback != null) {
                callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
            }
        }
    }

    private void executeLiteRtChat(
            long reqId,
            String systemPrompt,
            String userPrompt,
            String fallbackHistory,
            List<Bitmap> images,
            boolean enableThinking,
            long startMs,
            RewriteCallback callback
    ) {
        if (!prepareLiteRtForExecution(reqId, images, startMs, callback)) return;

        try {
            boolean usedVision = images != null && !images.isEmpty();
            final long[] lastEmit = {0L};
            String rawResult = LiteRtEngineBridge.generateChat(
                    systemPrompt,
                    userPrompt,
                    fallbackHistory,
                    images,
                    enableThinking,
                    (chunk, accumulated, thinking) -> {
                        if (reqId != requestSeq.get() || callback == null) return;
                        long now = System.currentTimeMillis();
                        if (now - lastEmit[0] >= 55L) {
                            lastEmit[0] = now;
                            if (thinking) {
                                callback.onChunk("Thinking deeply on " + getLiteRtShortName() + "...");
                            } else {
                                String display = stripThoughtTags(accumulated).trim();
                                if (!display.isEmpty()) callback.onChunk(display);
                            }
                        }
                    }
            );

            if (reqId != requestSeq.get()) return;
            deliverLiteRtSuccess(rawResult, false, usedVision, enableThinking, startMs, callback);
        } catch (InterruptedException stopped) {
            if (reqId == requestSeq.get() && callback != null) {
                callback.onResult(false, "", "Stopped.", System.currentTimeMillis() - startMs);
            }
        } catch (Throwable t) {
            if (reqId != requestSeq.get()) return;
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            if (callback != null) {
                callback.onResult(false, "", describeError(cause), System.currentTimeMillis() - startMs);
            }
        }
    }

    private boolean prepareLiteRtForExecution(
            long reqId,
            List<Bitmap> images,
            long startMs,
            RewriteCallback callback
    ) {
        if (!LiteRtEngineBridge.isLoaded()) {
            if (reqId == requestSeq.get() && callback != null) {
                callback.onChunk("Loading " + getLiteRtShortName() + " into RAM...");
            }
            String loadErr = ensureLiteRtLoadedSync();
            if (reqId != requestSeq.get()) return false;
            if (!loadErr.isEmpty()) {
                if (callback != null) {
                    callback.onResult(false, "", loadErr, System.currentTimeMillis() - startMs);
                }
                return false;
            }
        }

        if (images != null && !images.isEmpty()) {
            if (!LiteRtEngineBridge.isVisionSupported()) {
                if (callback != null) {
                    callback.onResult(
                            false,
                            "",
                            getLiteRtShortName() + " loaded in text-only mode (vision backend unavailable on this device).",
                            System.currentTimeMillis() - startMs
                    );
                }
                return false;
            }
            if (reqId == requestSeq.get() && callback != null) {
                String label = images.size() > 1
                        ? ("Reading " + images.size() + " pages with " + getLiteRtShortName() + " Vision...")
                        : ("Reading image with " + getLiteRtShortName() + " Vision...");
                callback.onChunk(label);
            }
        }
        return true;
    }

    private void deliverLiteRtSuccess(
            String rawResult,
            boolean cleanOutput,
            boolean usedVision,
            boolean usedThinking,
            long startMs,
            RewriteCallback callback
    ) {
        long elapsed = System.currentTimeMillis() - startMs;
        String cleaned = cleanOutput ? cleanModelOutput(rawResult) : stripThoughtTags(rawResult).trim();
        if (cleaned.isEmpty()) {
            if (callback != null) {
                callback.onResult(false, "", getLiteRtShortName() + " returned empty text.", elapsed);
            }
            return;
        }

        String backend = LiteRtEngineBridge.getActiveBackendLabel();
        double tps = LiteRtEngineBridge.getLastTokensPerSec();
        String speedTag = tps > 0.1 ? String.format(Locale.US, " · %.1f tok/s", tps) : "";
        String info = getLiteRtShortName()
                + (usedVision ? " · Vision" : "")
                + (usedThinking ? " · Think" : "")
                + speedTag
                + (backend.isEmpty() ? "" : " · " + backend);
        if (callback != null) {
            callback.onResult(true, cleaned, info, elapsed);
        }
    }

    private static void recycleBitmaps(List<Bitmap> list) {
        if (list == null) return;
        for (Bitmap b : list) {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
        list.clear();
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
        cancelCurrent();
        executor.shutdown();
    }
}
