package com.qc.blesppdebug;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 自定义快捷指令持久化（SharedPreferences + JSON）
 */
public class CommandStore {
    public static class Cmd {
        public String name;
        public String hex;

        public Cmd(String name, String hex) {
            this.name = name;
            this.hex = hex;
        }
    }

    private static final String PREF = "commands";
    private static final String KEY = "list";
    private final SharedPreferences sp;

    public CommandStore(Context ctx) {
        sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public List<Cmd> load() {
        String json = sp.getString(KEY, null);
        if (json == null) return defaults();
        List<Cmd> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new Cmd(o.optString("name"), o.optString("hex")));
            }
        } catch (Exception e) {
            return defaults();
        }
        return list;
    }

    public void save(List<Cmd> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Cmd c : list) {
                JSONObject o = new JSONObject();
                o.put("name", c.name);
                o.put("hex", c.hex);
                arr.put(o);
            }
        } catch (Exception ignored) {
        }
        sp.edit().putString(KEY, arr.toString()).apply();
    }

    public static List<Cmd> defaults() {
        List<Cmd> list = new ArrayList<>();
        list.add(new Cmd("心跳 Ping", "55 AA 00 00 00 00 01 0A 00 0A"));
        list.add(new Cmd("设备信息", "55 AA 00 00 00 00 02 0A 00 0B"));
        list.add(new Cmd("查询状态", "55 AA 00 00 00 00 03 0A 00 0C"));
        list.add(new Cmd("回环测试", "55 AA 00 00 00 00 04 0C 00 11 22 42"));
        return list;
    }

    /**
     * 按完整帧修正长度(偏移7~8,小端)与校验(最后一字节=前面所有字节累加和)
     * @return 修正后的 HEX，帧太短返回 null
     */
    public static String fixFrame(String hex) {
        byte[] b = HexUtil.hexToBytes(hex);
        if (b == null || b.length < 10) return null;
        int len = b.length;
        b[7] = (byte) (len & 0xFF);
        b[8] = (byte) ((len >> 8) & 0xFF);
        int sum = 0;
        for (int i = 0; i < len - 1; i++) sum += b[i] & 0xFF;
        b[len - 1] = (byte) (sum & 0xFF);
        return HexUtil.bytesToHex(b);
    }
}
