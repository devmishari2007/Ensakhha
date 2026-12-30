package com.defha.ensakhha;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local history library stored as JSON in the app's private files. */
public final class Store {
    public static final String SRC_SCREEN = "شاشة";
    public static final String SRC_IMAGE = "صورة";
    public static final String SRC_COPIED = "منسوخ";
    public static final String SRC_SHARED = "مشاركة";
    public static final String SRC_MANUAL = "يدوي";
    public static final String SRC_TRANSLATION = "ترجمة";

    public static final class Item {
        public long id;
        public String text;
        public String source;
        public long time;
        public boolean pinned;

        Item(long id, String text, String source, long time, boolean pinned) {
            this.id = id; this.text = text; this.source = source;
            this.time = time; this.pinned = pinned;
        }
    }

    private final File file;
    private List<Item> items;

    public Store(Context ctx) {
        file = new File(ctx.getFilesDir(), "history.json");
    }

    public synchronized List<Item> all() {
        load();
        List<Item> copy = new ArrayList<>(items);
        Collections.sort(copy, (a, b) -> {
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return Long.compare(b.time, a.time);
        });
        return copy;
    }

    public synchronized List<Item> search(String query) {
        List<Item> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase();
        for (Item it : all()) {
            if (q.isEmpty() || it.text.toLowerCase().contains(q)
                    || it.source.contains(q)) out.add(it);
        }
        return out;
    }

    /** Adds an item; returns it, or null when empty/duplicate. */
    public synchronized Item add(String text, String source) {
        if (text == null || text.trim().isEmpty()) return null;
        load();
        String key = TextTools.dedupeKey(text);
        for (Item it : items) {
            if (TextTools.dedupeKey(it.text).equals(key)) return null;
        }
        Item it = new Item(System.currentTimeMillis(), text.trim(), source,
                System.currentTimeMillis(), false);
        items.add(0, it);
        save();
        return it;
    }

    public synchronized boolean exists(String text) {
        load();
        String key = TextTools.dedupeKey(text);
        for (Item it : items) {
            if (TextTools.dedupeKey(it.text).equals(key)) return true;
        }
        return false;
    }

    public synchronized void remove(long id) {
        load();
        items.removeIf(it -> it.id == id);
        save();
    }

    public synchronized void togglePin(long id) {
        load();
        for (Item it : items) if (it.id == id) it.pinned = !it.pinned;
        save();
    }

    public synchronized void updateText(long id, String text) {
        load();
        for (Item it : items) if (it.id == id) it.text = text;
        save();
    }

    public synchronized String exportAllText() {
        StringBuilder sb = new StringBuilder();
        for (Item it : all()) {
            sb.append(it.text).append("\n\n---\n\n");
        }
        return sb.toString().trim();
    }

    private void load() {
        if (items != null) return;
        items = new ArrayList<>();
        try {
            if (!file.exists()) return;
            byte[] data = new byte[(int) file.length()];
            try (FileInputStream in = new FileInputStream(file)) {
                int off = 0;
                while (off < data.length) {
                    int n = in.read(data, off, data.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            JSONArray arr = new JSONArray(new String(data, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                items.add(new Item(o.optLong("id"), o.optString("text"),
                        o.optString("source", SRC_MANUAL), o.optLong("time"),
                        o.optBoolean("pinned")));
            }
        } catch (Exception ignored) {
            items = new ArrayList<>();
        }
    }

    private void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("text", it.text);
                o.put("source", it.source);
                o.put("time", it.time);
                o.put("pinned", it.pinned);
                arr.put(o);
            }
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }
}
