package com.glowwrite.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 100% offline multi-session local chat library inside app-private storage.
 * Auto-migrates legacy single-thread auratype_chat_history.json on first load.
 */
public final class ChatStore {

    private static final String V2_FILE_NAME = "auratype_chats_v2.json";
    private static final String LEGACY_FILE_NAME = "auratype_chat_history.json";
    private static final String PREFS_NAME = "auratype_ai_prefs";
    private static final String KEY_ACTIVE_SESSION = "active_chat_session_id";
    private static final int MAX_SESSIONS = 30;
    private static final int MAX_ENTRIES_PER_SESSION = 60;

    public static final class ChatEntry {
        public final boolean isUser;
        public final String text;
        public final String meta;

        public ChatEntry(boolean isUser, String text, String meta) {
            this.isUser = isUser;
            this.text = text != null ? text : "";
            this.meta = meta != null ? meta : "";
        }
    }

    public static final class ChatSession {
        public final String id;
        public String title;
        public long updatedAt;
        public final List<ChatEntry> entries;

        public ChatSession(String id, String title, long updatedAt, List<ChatEntry> entries) {
            this.id = (id != null && !id.isEmpty()) ? id : UUID.randomUUID().toString();
            this.title = title != null ? title : "";
            this.updatedAt = updatedAt;
            this.entries = entries != null ? entries : new ArrayList<>();
        }

        public static ChatSession createEmpty() {
            return new ChatSession(UUID.randomUUID().toString(), "", System.currentTimeMillis(), new ArrayList<>());
        }
    }

    private ChatStore() {
    }

    private static File v2File(Context ctx) {
        return new File(ctx.getNoBackupFilesDir(), V2_FILE_NAME);
    }

    private static File legacyFile(Context ctx) {
        return new File(ctx.getNoBackupFilesDir(), LEGACY_FILE_NAME);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void setActiveSessionId(Context ctx, String sessionId) {
        prefs(ctx).edit().putString(KEY_ACTIVE_SESSION, sessionId != null ? sessionId : "").apply();
    }

    public static List<ChatSession> loadAllSessions(Context ctx) {
        migrateLegacyIfNeeded(ctx);
        List<ChatSession> sessions = new ArrayList<>();
        File f = v2File(ctx);
        if (!f.exists() || !f.isFile() || f.length() == 0L) return sessions;
        try {
            String raw = readFileUtf8(f);
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String id = obj.optString("id", UUID.randomUUID().toString());
                String title = obj.optString("title", "");
                long updatedAt = obj.optLong("updatedAt", 0L);
                JSONArray items = obj.optJSONArray("entries");
                List<ChatEntry> entries = new ArrayList<>();
                if (items != null) {
                    for (int j = 0; j < items.length(); j++) {
                        JSONObject eObj = items.optJSONObject(j);
                        if (eObj == null) continue;
                        entries.add(new ChatEntry(
                                eObj.optBoolean("u", false),
                                eObj.optString("t", ""),
                                eObj.optString("m", "")
                        ));
                    }
                }
                if (!entries.isEmpty()) {
                    sessions.add(new ChatSession(id, title, updatedAt, entries));
                }
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(sessions, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return sessions;
    }

    public static ChatSession loadActiveSession(Context ctx) {
        List<ChatSession> all = loadAllSessions(ctx);
        if (all.isEmpty()) return ChatSession.createEmpty();
        String activeId = prefs(ctx).getString(KEY_ACTIVE_SESSION, "");
        if (activeId != null && !activeId.isEmpty()) {
            for (ChatSession s : all) {
                if (activeId.equals(s.id)) return s;
            }
        }
        setActiveSessionId(ctx, all.get(0).id);
        return all.get(0);
    }

    public static void saveSession(Context ctx, ChatSession session) {
        if (session == null || session.entries.isEmpty()) return;
        if (session.title == null || session.title.trim().isEmpty()) {
            session.title = deriveTitle(session.entries);
        }
        session.updatedAt = System.currentTimeMillis();

        List<ChatSession> all = loadAllSessions(ctx);
        List<ChatSession> next = new ArrayList<>();
        next.add(session);
        for (ChatSession s : all) {
            if (!session.id.equals(s.id)) {
                next.add(s);
            }
        }
        while (next.size() > MAX_SESSIONS) {
            next.remove(next.size() - 1);
        }
        writeAllSessions(ctx, next);
        setActiveSessionId(ctx, session.id);
    }

    public static void deleteSession(Context ctx, String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) return;
        List<ChatSession> all = loadAllSessions(ctx);
        List<ChatSession> next = new ArrayList<>();
        for (ChatSession s : all) {
            if (!sessionId.equals(s.id)) next.add(s);
        }
        writeAllSessions(ctx, next);
        String activeId = prefs(ctx).getString(KEY_ACTIVE_SESSION, "");
        if (sessionId.equals(activeId)) {
            setActiveSessionId(ctx, next.isEmpty() ? "" : next.get(0).id);
        }
    }

    public static String exportSessionAsMarkdown(ChatSession session) {
        if (session == null || session.entries.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        String title = (session.title != null && !session.title.isEmpty()) ? session.title : "AuraType Chat";
        sb.append("# ").append(title).append("\n\n");
        for (ChatEntry e : session.entries) {
            if (e.isUser) {
                sb.append("**You:**\n").append(e.text).append("\n\n");
            } else {
                sb.append("**AuraType");
                if (!e.meta.isEmpty()) sb.append(" (").append(e.meta).append(")");
                sb.append(":**\n").append(e.text).append("\n\n");
            }
        }
        return sb.toString().trim();
    }

    private static String deriveTitle(List<ChatEntry> entries) {
        for (ChatEntry e : entries) {
            if (e.isUser && !e.text.trim().isEmpty()) {
                String clean = e.text.replaceAll("\\s+", " ").trim();
                return clean.length() > 44 ? clean.substring(0, 44).trim() + "…" : clean;
            }
        }
        return "Untitled Chat";
    }

    private static void migrateLegacyIfNeeded(Context ctx) {
        File legacy = legacyFile(ctx);
        File v2 = v2File(ctx);
        if (!legacy.exists() || v2.exists()) return;
        try {
            JSONArray arr = new JSONArray(readFileUtf8(legacy));
            List<ChatEntry> entries = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                entries.add(new ChatEntry(
                        obj.optBoolean("u", false),
                        obj.optString("t", ""),
                        obj.optString("m", "")
                ));
            }
            if (!entries.isEmpty()) {
                ChatSession migrated = new ChatSession(
                        UUID.randomUUID().toString(),
                        deriveTitle(entries),
                        legacy.lastModified(),
                        entries
                );
                writeAllSessions(ctx, Collections.singletonList(migrated));
                setActiveSessionId(ctx, migrated.id);
            }
            legacy.delete();
        } catch (Throwable ignored) {
        }
    }

    private static String readFileUtf8(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeAllSessions(Context ctx, List<ChatSession> sessions) {
        try {
            JSONArray root = new JSONArray();
            for (ChatSession s : sessions) {
                if (s.entries.isEmpty()) continue;
                JSONObject obj = new JSONObject();
                obj.put("id", s.id);
                obj.put("title", s.title != null ? s.title : deriveTitle(s.entries));
                obj.put("updatedAt", s.updatedAt);

                JSONArray items = new JSONArray();
                int start = Math.max(0, s.entries.size() - MAX_ENTRIES_PER_SESSION);
                for (int i = start; i < s.entries.size(); i++) {
                    ChatEntry e = s.entries.get(i);
                    JSONObject eObj = new JSONObject();
                    eObj.put("u", e.isUser);
                    eObj.put("t", e.text);
                    eObj.put("m", e.meta);
                    items.put(eObj);
                }
                obj.put("entries", items);
                root.put(obj);
            }
            try (FileOutputStream fos = new FileOutputStream(v2File(ctx), false)) {
                fos.write(root.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Throwable ignored) {
        }
    }
}
