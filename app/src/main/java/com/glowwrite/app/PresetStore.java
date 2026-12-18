package com.glowwrite.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 100% offline storage for user-defined 1-tap writing presets shared between
 * MainActivity Workspace and the floating RewriteActivity tray.
 */
public final class PresetStore {

    private static final String FILE_NAME = "auratype_custom_presets.json";
    private static final int MAX_PRESETS = 20;

    public static final class CustomPreset {
        public final String id;
        public final String label;
        public final String instruction;

        public CustomPreset(String id, String label, String instruction) {
            this.id = id != null ? id : UUID.randomUUID().toString();
            this.label = label != null ? label.trim() : "";
            this.instruction = instruction != null ? instruction.trim() : "";
        }
    }

    private PresetStore() {
    }

    private static File file(Context ctx) {
        return new File(ctx.getNoBackupFilesDir(), FILE_NAME);
    }

    public static List<CustomPreset> load(Context ctx) {
        List<CustomPreset> list = new ArrayList<>();
        File f = file(ctx);
        if (!f.exists() || !f.isFile() || f.length() == 0L) return list;
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            JSONArray arr = new JSONArray(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String label = o.optString("label", "").trim();
                String instr = o.optString("instruction", "").trim();
                if (!label.isEmpty() && !instr.isEmpty()) {
                    list.add(new CustomPreset(o.optString("id", ""), label, instr));
                }
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    public static CustomPreset add(Context ctx, String label, String instruction) {
        String cleanLabel = label != null ? label.trim() : "";
        String cleanInstr = instruction != null ? instruction.trim() : "";
        if (cleanLabel.isEmpty() || cleanInstr.isEmpty()) return null;

        List<CustomPreset> list = load(ctx);
        CustomPreset created = new CustomPreset(UUID.randomUUID().toString(), cleanLabel, cleanInstr);
        list.add(created);
        while (list.size() > MAX_PRESETS) {
            list.remove(0);
        }
        save(ctx, list);
        return created;
    }

    public static void delete(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        List<CustomPreset> list = load(ctx);
        List<CustomPreset> next = new ArrayList<>();
        for (CustomPreset p : list) {
            if (!id.equals(p.id)) next.add(p);
        }
        save(ctx, next);
    }

    public static CustomPreset findById(Context ctx, String id) {
        if (id == null || id.isEmpty()) return null;
        for (CustomPreset p : load(ctx)) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    private static void save(Context ctx, List<CustomPreset> list) {
        File f = file(ctx);
        try {
            JSONArray arr = new JSONArray();
            for (CustomPreset p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("label", p.label);
                o.put("instruction", p.instruction);
                arr.put(o);
            }
            try (FileOutputStream fos = new FileOutputStream(f, false)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
        } catch (Throwable ignored) {
        }
    }
}
