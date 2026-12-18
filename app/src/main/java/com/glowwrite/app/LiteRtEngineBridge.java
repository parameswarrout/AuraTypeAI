package com.glowwrite.app;

import android.graphics.Bitmap;
import android.util.Log;

import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.Content;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;
import com.google.ai.edge.litertlm.Message;
import com.google.ai.edge.litertlm.MessageCallback;
import com.google.ai.edge.litertlm.SamplerConfig;
import com.google.ai.edge.litertlm.ThinkingConfig;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe singleton bridge around Google LiteRT-LM (`litertlm-android`) so
 * MainActivity and RewriteActivity share one in-RAM `.litertlm` / Gemma 4 engine
 * completely offline on GPU/CPU with persistent KV-cached chat, multi-image vision,
 * optional Deep Thinking, and idle RAM auto-unload.
 */
public final class LiteRtEngineBridge {

    private static final String TAG = "LiteRtEngineBridge";
    public static final int MAX_IMAGES_PER_TURN = 3;
    private static final int PREFERRED_MAX_TOKENS = 4096;
    private static final int FALLBACK_MAX_TOKENS = 2048;
    private static final int THINKING_TOKEN_BUDGET = 384;
    private static final long IDLE_UNLOAD_MINUTES = 10L;

    public interface StreamCallback {
        void onToken(String chunk, String accumulated, boolean isThinkingPhase);
    }

    private static final class BackendAttempt {
        final String label;
        final Backend textBackend;
        final Backend visionBackend;
        final int maxTokens;

        BackendAttempt(String label, Backend textBackend, Backend visionBackend, int maxTokens) {
            this.label = label;
            this.textBackend = textBackend;
            this.visionBackend = visionBackend;
            this.maxTokens = maxTokens;
        }
    }

    private static final Object ENGINE_LOCK = new Object();
    private static final AtomicBoolean CANCEL_REQUESTED = new AtomicBoolean(false);
    private static final AtomicBoolean GENERATING = new AtomicBoolean(false);
    private static final ScheduledExecutorService IDLE_SCHEDULER = Executors.newSingleThreadScheduledExecutor();

    private static volatile Engine engine;
    private static volatile String loadedModelPath = "";
    private static volatile String activeBackendLabel = "";
    private static volatile boolean visionSupported = false;
    private static volatile int activeMaxTokens = FALLBACK_MAX_TOKENS;
    private static volatile boolean autoUnloadEnabled = true;
    private static volatile double lastTokensPerSec = 0.0;

    private static volatile Conversation activeConversation;
    private static volatile Conversation persistentChatConversation;
    private static volatile String persistentChatSystemPrompt = "";
    private static volatile ScheduledFuture<?> idleUnloadTask;

    private LiteRtEngineBridge() {
    }

    public static boolean isLoaded() {
        synchronized (ENGINE_LOCK) {
            return engine != null && engine.isInitialized();
        }
    }

    public static boolean isGenerating() {
        return GENERATING.get();
    }

    public static String getLoadedModelPath() {
        return loadedModelPath;
    }

    public static String getActiveBackendLabel() {
        return activeBackendLabel;
    }

    public static boolean isVisionSupported() {
        return visionSupported;
    }

    public static double getLastTokensPerSec() {
        return lastTokensPerSec;
    }

    public static void setAutoUnloadEnabled(boolean enabled) {
        autoUnloadEnabled = enabled;
        synchronized (ENGINE_LOCK) {
            if (!enabled) {
                cancelIdleUnloadLocked();
            } else if (engine != null && engine.isInitialized() && !GENERATING.get()) {
                scheduleIdleUnloadLocked();
            }
        }
    }

    public static boolean isAutoUnloadEnabled() {
        return autoUnloadEnabled;
    }

    public static String initialize(String modelPath, String cacheDir, boolean useGpu) throws Exception {
        if (modelPath == null || modelPath.trim().isEmpty()) {
            throw new IllegalArgumentException("LiteRT-LM model path is empty.");
        }
        File modelFile = new File(modelPath);
        if (!modelFile.exists() || !modelFile.isFile() || modelFile.length() <= 0L) {
            throw new IllegalArgumentException("LiteRT-LM model file is missing or empty: " + modelPath);
        }

        String resolvedCacheDir = null;
        if (cacheDir != null && !cacheDir.trim().isEmpty()) {
            File cDir = new File(cacheDir);
            if (!cDir.exists()) {
                cDir.mkdirs();
            }
            resolvedCacheDir = cDir.getAbsolutePath();
        }

        synchronized (ENGINE_LOCK) {
            if (engine != null && engine.isInitialized() && modelPath.equals(loadedModelPath)) {
                scheduleIdleUnloadLocked();
                return activeBackendLabel;
            }
            unloadLocked();

            List<BackendAttempt> attempts = buildBackendAttempts(useGpu);
            Throwable lastError = null;

            for (BackendAttempt attempt : attempts) {
                Engine candidate = null;
                try {
                    EngineConfig config = new EngineConfig(
                            modelPath,
                            attempt.textBackend,
                            attempt.visionBackend,
                            null,
                            attempt.maxTokens,
                            attempt.visionBackend != null ? MAX_IMAGES_PER_TURN : null,
                            resolvedCacheDir
                    );
                    candidate = new Engine(config);
                    candidate.initialize();

                    engine = candidate;
                    loadedModelPath = modelPath;
                    activeBackendLabel = attempt.label;
                    visionSupported = attempt.visionBackend != null;
                    activeMaxTokens = attempt.maxTokens;
                    scheduleIdleUnloadLocked();
                    Log.i(TAG, "LiteRT-LM initialized (" + activeBackendLabel + ", ctx=" + activeMaxTokens + ") for " + modelFile.getName());
                    return activeBackendLabel;
                } catch (Throwable t) {
                    Log.w(TAG, "LiteRT-LM init attempt '" + attempt.label + "' (ctx=" + attempt.maxTokens + ") failed: " + t.getMessage());
                    lastError = t;
                    if (candidate != null) {
                        try {
                            candidate.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }

            throw new Exception(
                    "Failed to load LiteRT-LM model: " + (lastError != null && lastError.getMessage() != null
                            ? lastError.getMessage()
                            : "Unknown error"),
                    lastError
            );
        }
    }

    public static void unload() {
        synchronized (ENGINE_LOCK) {
            unloadLocked();
        }
    }

    public static void unloadIfIdle() {
        synchronized (ENGINE_LOCK) {
            if (!GENERATING.get() && engine != null) {
                Log.i(TAG, "Auto-unloading idle LiteRT-LM model to free RAM");
                unloadLocked();
            }
        }
    }

    public static void resetChatSession() {
        synchronized (ENGINE_LOCK) {
            closePersistentChatLocked();
        }
    }

    public static void cancel() {
        CANCEL_REQUESTED.set(true);
        Conversation conv = activeConversation;
        if (conv != null) {
            try {
                conv.cancelProcess();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * One-shot generation (used for rewrites & smart replies) — creates and closes its own Conversation.
     */
    public static String generateOneShot(
            String prompt,
            List<Bitmap> bitmaps,
            boolean enableThinking,
            StreamCallback callback
    ) throws Exception {
        Engine currentEngine = requireEngine();
        SamplerConfig sampler = new SamplerConfig(40, 0.9, 0.25, 42);
        ConversationConfig convConfig = new ConversationConfig(
                null,
                Collections.emptyList(),
                Collections.emptyList(),
                sampler
        );
        Conversation conversation = currentEngine.createConversation(convConfig);
        try {
            return runOnConversation(conversation, prompt, bitmaps, enableThinking, callback);
        } finally {
            try {
                conversation.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Persistent KV-cached chat generation — reuses the active chat Conversation across turns
     * until reset, system prompt change, or KV-cache token budget approaches capacity.
     */
    public static String generateChat(
            String systemInstruction,
            String userPrompt,
            String fallbackHistoryForFreshSession,
            List<Bitmap> bitmaps,
            boolean enableThinking,
            StreamCallback callback
    ) throws Exception {
        Engine currentEngine = requireEngine();
        String normSystem = systemInstruction != null ? systemInstruction : "";
        boolean createdFresh = false;
        Conversation conversation;

        synchronized (ENGINE_LOCK) {
            boolean needsNew = persistentChatConversation == null
                    || !safeIsAlive(persistentChatConversation)
                    || !normSystem.equals(persistentChatSystemPrompt)
                    || safeTokenCount(persistentChatConversation) >= Math.max(1024, activeMaxTokens - 700);
            if (needsNew) {
                closePersistentChatLocked();
                SamplerConfig sampler = new SamplerConfig(40, 0.92, 0.45, 42);
                Contents sysContents = normSystem.isEmpty() ? null : Contents.Companion.of(normSystem);
                ConversationConfig convConfig = new ConversationConfig(
                        sysContents,
                        Collections.emptyList(),
                        Collections.emptyList(),
                        sampler
                );
                persistentChatConversation = currentEngine.createConversation(convConfig);
                persistentChatSystemPrompt = normSystem;
                createdFresh = true;
            }
            conversation = persistentChatConversation;
        }

        String effectivePrompt = userPrompt;
        if (createdFresh && fallbackHistoryForFreshSession != null && !fallbackHistoryForFreshSession.trim().isEmpty()) {
            effectivePrompt = "Previous conversation context:\n" + fallbackHistoryForFreshSession.trim()
                    + "\n\nCurrent message:\n" + userPrompt;
        }

        try {
            return runOnConversation(conversation, effectivePrompt, bitmaps, enableThinking, callback);
        } catch (Throwable t) {
            // Reset persistent session on cancellation/error so KV state stays uncorrupted
            resetChatSession();
            if (t instanceof Exception) throw (Exception) t;
            throw new Exception(t);
        }
    }

    private static Engine requireEngine() {
        synchronized (ENGINE_LOCK) {
            if (engine == null || !engine.isInitialized()) {
                throw new IllegalStateException("LiteRT-LM model is not loaded into RAM.");
            }
            cancelIdleUnloadLocked();
            return engine;
        }
    }

    private static String runOnConversation(
            Conversation conversation,
            String prompt,
            List<Bitmap> bitmaps,
            boolean enableThinking,
            StreamCallback callback
    ) throws Exception {
        CANCEL_REQUESTED.set(false);
        GENERATING.set(true);
        activeConversation = conversation;

        try {
            List<Content> parts = new ArrayList<>();
            if (bitmaps != null && !bitmaps.isEmpty()) {
                if (!visionSupported) {
                    throw new IllegalStateException("Loaded LiteRT-LM model initialized without vision support.");
                }
                int count = 0;
                for (Bitmap bmp : bitmaps) {
                    if (bmp == null || bmp.isRecycled()) continue;
                    if (count >= MAX_IMAGES_PER_TURN) break;
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, out);
                    parts.add(new Content.ImageBytes(out.toByteArray()));
                    count++;
                }
            }
            parts.add(new Content.Text(prompt != null ? prompt : ""));
            Contents contents = Contents.Companion.of(parts);

            final StringBuilder accumulated = new StringBuilder();
            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicReference<Throwable> failureRef = new AtomicReference<>(null);
            final AtomicInteger chunkCount = new AtomicInteger(0);
            final long genStartMs = System.currentTimeMillis();
            ThinkingConfig thinkingCfg = enableThinking
                    ? new ThinkingConfig(true, THINKING_TOKEN_BUDGET)
                    : new ThinkingConfig(false);

            conversation.sendMessageAsync(
                    contents,
                    new MessageCallback() {
                        @Override
                        public void onMessage(Message message) {
                            if (CANCEL_REQUESTED.get()) return;
                            String chunk = extractText(message);
                            boolean hasThought = hasThoughtChannel(message);
                            if (!chunk.isEmpty()) {
                                chunkCount.incrementAndGet();
                                String snapshot;
                                synchronized (accumulated) {
                                    accumulated.append(chunk);
                                    snapshot = accumulated.toString();
                                }
                                if (callback != null) {
                                    callback.onToken(chunk, snapshot, false);
                                }
                            } else if (hasThought && callback != null) {
                                String snapshot;
                                synchronized (accumulated) {
                                    snapshot = accumulated.toString();
                                }
                                if (snapshot.isEmpty()) {
                                    callback.onToken("", "", true);
                                }
                            }
                        }

                        @Override
                        public void onDone() {
                            latch.countDown();
                        }

                        @Override
                        public void onError(Throwable throwable) {
                            failureRef.compareAndSet(null, throwable);
                            latch.countDown();
                        }
                    },
                    Collections.emptyMap(),
                    null,
                    null,
                    null,
                    null,
                    thinkingCfg
            );

            latch.await();

            if (CANCEL_REQUESTED.get()) {
                throw new InterruptedException("Generation stopped");
            }

            Throwable err = failureRef.get();
            if (err != null) {
                throw new Exception(err.getMessage() != null ? err.getMessage() : "LiteRT-LM inference failed", err);
            }

            String resultText;
            synchronized (accumulated) {
                resultText = accumulated.toString().trim();
            }
            if (resultText.isEmpty()) {
                throw new Exception("Model returned an empty response.");
            }
            long genElapsedMs = System.currentTimeMillis() - genStartMs;
            int chunks = chunkCount.get();
            if (genElapsedMs > 100L && chunks > 0) {
                lastTokensPerSec = (double) chunks / (genElapsedMs / 1000.0);
            }
            return resultText;
        } finally {
            activeConversation = null;
            GENERATING.set(false);
            synchronized (ENGINE_LOCK) {
                if (engine != null && engine.isInitialized()) {
                    scheduleIdleUnloadLocked();
                }
            }
        }
    }

    private static boolean safeIsAlive(Conversation c) {
        try {
            return c != null && c.isAlive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int safeTokenCount(Conversation c) {
        try {
            return c != null ? c.getTokenCount() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String extractText(Message message) {
        if (message == null || message.getContents() == null) return "";
        List<Content> parts = message.getContents().getContents();
        if (parts == null || parts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Content c : parts) {
            if (c instanceof Content.Text) {
                String t = ((Content.Text) c).getText();
                if (t != null) sb.append(t);
            }
        }
        return sb.toString();
    }

    private static boolean hasThoughtChannel(Message message) {
        if (message == null) return false;
        try {
            Map<String, String> channels = message.getChannels();
            if (channels == null || channels.isEmpty()) return false;
            String thought = channels.get("thought");
            return thought != null && !thought.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void closePersistentChatLocked() {
        if (persistentChatConversation != null) {
            try {
                persistentChatConversation.close();
            } catch (Throwable ignored) {
            }
            persistentChatConversation = null;
            persistentChatSystemPrompt = "";
        }
    }

    private static void cancelIdleUnloadLocked() {
        if (idleUnloadTask != null) {
            idleUnloadTask.cancel(false);
            idleUnloadTask = null;
        }
    }

    private static void scheduleIdleUnloadLocked() {
        cancelIdleUnloadLocked();
        if (!autoUnloadEnabled) return;
        idleUnloadTask = IDLE_SCHEDULER.schedule(
                LiteRtEngineBridge::unloadIfIdle,
                IDLE_UNLOAD_MINUTES,
                TimeUnit.MINUTES
        );
    }

    private static void unloadLocked() {
        CANCEL_REQUESTED.set(true);
        cancelIdleUnloadLocked();
        if (activeConversation != null) {
            try {
                activeConversation.cancelProcess();
            } catch (Throwable ignored) {
            }
            if (activeConversation != persistentChatConversation) {
                try {
                    activeConversation.close();
                } catch (Throwable ignored) {
                }
            }
            activeConversation = null;
        }
        closePersistentChatLocked();
        if (engine != null) {
            try {
                engine.close();
            } catch (Throwable ignored) {
            }
            engine = null;
        }
        loadedModelPath = "";
        activeBackendLabel = "";
        visionSupported = false;
        activeMaxTokens = FALLBACK_MAX_TOKENS;
    }

    private static List<BackendAttempt> buildBackendAttempts(boolean useGpu) {
        List<BackendAttempt> list = new ArrayList<>();
        if (useGpu) {
            list.add(new BackendAttempt("GPU + Vision", new Backend.GPU(), new Backend.GPU(), PREFERRED_MAX_TOKENS));
            list.add(new BackendAttempt("GPU + Vision", new Backend.GPU(), new Backend.GPU(), FALLBACK_MAX_TOKENS));
            list.add(new BackendAttempt("GPU + Vision CPU", new Backend.GPU(), new Backend.CPU(), FALLBACK_MAX_TOKENS));
            list.add(new BackendAttempt("GPU (Text)", new Backend.GPU(), null, FALLBACK_MAX_TOKENS));
        }
        list.add(new BackendAttempt("CPU + Vision", new Backend.CPU(), new Backend.CPU(), FALLBACK_MAX_TOKENS));
        list.add(new BackendAttempt("CPU (Text)", new Backend.CPU(), null, FALLBACK_MAX_TOKENS));
        return list;
    }
}
