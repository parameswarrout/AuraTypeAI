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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe singleton bridge around Google LiteRT-LM (`litertlm-android`) so
 * MainActivity and RewriteActivity share one in-RAM `.litertlm` / Gemma 4 engine
 * completely offline on GPU/CPU with text + multimodal image support.
 */
public final class LiteRtEngineBridge {

    private static final String TAG = "LiteRtEngineBridge";
    private static final int MAX_NUM_TOKENS = 2048;

    public interface StreamCallback {
        void onToken(String chunk, String accumulated);
    }

    private static final class BackendAttempt {
        final String label;
        final Backend textBackend;
        final Backend visionBackend;

        BackendAttempt(String label, Backend textBackend, Backend visionBackend) {
            this.label = label;
            this.textBackend = textBackend;
            this.visionBackend = visionBackend;
        }
    }

    private static final Object ENGINE_LOCK = new Object();
    private static final AtomicBoolean CANCEL_REQUESTED = new AtomicBoolean(false);

    private static volatile Engine engine;
    private static volatile String loadedModelPath = "";
    private static volatile String activeBackendLabel = "";
    private static volatile boolean visionSupported = false;
    private static volatile Conversation activeConversation;

    private LiteRtEngineBridge() {
    }

    public static boolean isLoaded() {
        synchronized (ENGINE_LOCK) {
            return engine != null && engine.isInitialized();
        }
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
                            MAX_NUM_TOKENS,
                            attempt.visionBackend != null ? 1 : null,
                            resolvedCacheDir
                    );
                    candidate = new Engine(config);
                    candidate.initialize();

                    engine = candidate;
                    loadedModelPath = modelPath;
                    activeBackendLabel = attempt.label;
                    visionSupported = attempt.visionBackend != null;
                    Log.i(TAG, "LiteRT-LM initialized (" + activeBackendLabel + ") for " + modelFile.getName());
                    return activeBackendLabel;
                } catch (Throwable t) {
                    Log.w(TAG, "LiteRT-LM init attempt '" + attempt.label + "' failed: " + t.getMessage());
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

    public static String generate(
            String prompt,
            Bitmap bitmap,
            boolean disableThinking,
            StreamCallback callback
    ) throws Exception {
        Engine currentEngine;
        synchronized (ENGINE_LOCK) {
            if (engine == null || !engine.isInitialized()) {
                throw new IllegalStateException("LiteRT-LM model is not loaded into RAM.");
            }
            currentEngine = engine;
        }

        CANCEL_REQUESTED.set(false);

        byte[] imageBytes = null;
        if (bitmap != null && !bitmap.isRecycled()) {
            if (!visionSupported) {
                throw new IllegalStateException("Loaded LiteRT-LM model initialized without vision support.");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
            imageBytes = out.toByteArray();
        }

        SamplerConfig sampler = new SamplerConfig(40, 0.9, 0.25, 42);
        ConversationConfig convConfig = new ConversationConfig(
                null,
                Collections.emptyList(),
                Collections.emptyList(),
                sampler
        );

        Conversation conversation = currentEngine.createConversation(convConfig);
        activeConversation = conversation;

        Contents contents = (imageBytes != null)
                ? Contents.Companion.of(Arrays.asList(new Content.ImageBytes(imageBytes), new Content.Text(prompt)))
                : Contents.Companion.of(prompt);

        final StringBuilder accumulated = new StringBuilder();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Throwable> failureRef = new AtomicReference<>(null);
        ThinkingConfig thinkingCfg = disableThinking ? new ThinkingConfig(false) : null;

        try {
            conversation.sendMessageAsync(
                    contents,
                    new MessageCallback() {
                        @Override
                        public void onMessage(Message message) {
                            if (CANCEL_REQUESTED.get()) return;
                            String chunk = extractText(message);
                            if (!chunk.isEmpty()) {
                                String snapshot;
                                synchronized (accumulated) {
                                    accumulated.append(chunk);
                                    snapshot = accumulated.toString();
                                }
                                if (callback != null) {
                                    callback.onToken(chunk, snapshot);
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
                throw new InterruptedException("Generation cancelled");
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
            return resultText;
        } finally {
            activeConversation = null;
            try {
                conversation.close();
            } catch (Throwable ignored) {
            }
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

    private static void unloadLocked() {
        CANCEL_REQUESTED.set(true);
        if (activeConversation != null) {
            try {
                activeConversation.cancelProcess();
            } catch (Throwable ignored) {
            }
            try {
                activeConversation.close();
            } catch (Throwable ignored) {
            }
            activeConversation = null;
        }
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
    }

    private static List<BackendAttempt> buildBackendAttempts(boolean useGpu) {
        List<BackendAttempt> list = new ArrayList<>();
        if (useGpu) {
            list.add(new BackendAttempt("GPU + Vision", new Backend.GPU(), new Backend.GPU()));
            list.add(new BackendAttempt("GPU + Vision CPU", new Backend.GPU(), new Backend.CPU()));
            list.add(new BackendAttempt("GPU (Text)", new Backend.GPU(), null));
        }
        list.add(new BackendAttempt("CPU + Vision", new Backend.CPU(), new Backend.CPU()));
        list.add(new BackendAttempt("CPU (Text)", new Backend.CPU(), null));
        return list;
    }
}
