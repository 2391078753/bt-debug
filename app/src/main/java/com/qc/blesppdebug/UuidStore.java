package com.qc.blesppdebug;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 常用 SPP UUID 持久化管理（SharedPreferences + JSON）
 */
public class UuidStore {
    public static class Item {
        public String name;
        public String uuid;

        public Item(String name, String uuid) {
            this.name = name;
            this.uuid = uuid;
        }
    }

    private static final String PREF = "spp_config";
    private static final String KEY_LIST = "saved_uuids";
    private static final String KEY_LAST = "last_uuid";
    private final SharedPreferences sp;

    public UuidStore(Context ctx) {
        sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public List<Item> load() {
        String json = sp.getString(KEY_LIST, null);
        if (json == null) return defaults();
        List<Item> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String n = o.optString("name").trim();
                String u = o.optString("uuid").trim();
                if (!n.isEmpty() && !u.isEmpty()) {
                    list.add(new Item(n, u));
                }
            }
        } catch (Exception e) {
            return defaults();
        }
        return list.isEmpty() ? defaults() : list;
    }

    public void save(List<Item> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Item it : list) {
                JSONObject o = new JSONObject();
                o.put("name", it.name);
                o.put("uuid", it.uuid);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        sp.edit().putString(KEY_LIST, arr.toString()).apply();
    }

    public String loadLast() {
        return sp.getString(KEY_LAST, "").trim();
    }

    public void saveLast(String uuid) {
        if (uuid == null || uuid.trim().isEmpty()) return;
        sp.edit().putString(KEY_LAST, uuid.trim()).apply();
    }

    public static List<Item> defaults() {
        List<Item> list = new ArrayList<>();
        list.add(new Item("测试-SPP", SppManager.STD_SPP_UUID));
        return list;
    }
}
