package com.qc.blesppdebug;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 美化版 BLE 扫描连接弹窗：支持搜索过滤、彩色 RSSI 徽章、信号排序、无名设备开关
 */
@SuppressLint("MissingPermission")
public class BleScanDialog {
    public interface Callback {
        void onDeviceSelected(BluetoothDevice device);
        void onRestartScan();
        void onStopScan();
    }

    private static class Item {
        BluetoothDevice device;
        String name;
        String addr;
        int rssi;
    }

    private static final int PRIMARY = Color.parseColor("#4F46E5");
    private static final int PRIMARY_SOFT = Color.parseColor("#EEF2FF");
    private static final int TEXT = Color.parseColor("#0F172A");
    private static final int SUB = Color.parseColor("#64748B");
    private static final int LINE = Color.parseColor("#E2E8F0");
    private static final int OK = Color.parseColor("#16A34A");
    private static final int OK_SOFT = Color.parseColor("#DCFCE7");
    private static final int WARN = Color.parseColor("#D97706");
    private static final int WARN_SOFT = Color.parseColor("#FEF3C7");
    private static final int WEAK = Color.parseColor("#DC2626");
    private static final int WEAK_SOFT = Color.parseColor("#FEE2E2");

    private final Context ctx;
    private final Callback cb;
    private final Map<String, Item> allItems = new LinkedHashMap<>();
    private final List<Item> shown = new ArrayList<>();

    private Dialog dialog;
    private DeviceAdapter adapter;
    private TextView tvCount;
    private ProgressBar pbScan;
    private TextView btnScanToggle;
    private String filter = "";
    private boolean showUnnamed = false;
    private boolean scanning = true;

    public BleScanDialog(Context ctx, Callback cb) {
        this.ctx = ctx;
        this.cb = cb;
    }

    public void show() {
        dialog = new Dialog(ctx);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(rounded(Color.WHITE, 0, dp(20)));
        root.setPadding(dp(16), dp(16), dp(16), dp(14));

        // 标题栏
        LinearLayout head = hbox();
        TextView title = new TextView(ctx);
        title.setText("扫描 BLE 设备");
        title.setTextColor(TEXT);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pbScan = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall);
        pbScan.setIndeterminateTintList(ColorStateList.valueOf(PRIMARY));
        head.addView(pbScan);

        TextView close = new TextView(ctx);
        close.setText("✕");
        close.setTextColor(SUB);
        close.setTextSize(16);
        close.setPadding(dp(12), dp(4), dp(4), dp(4));
        close.setOnClickListener(v -> dismiss());
        head.addView(close);
        root.addView(head);

        // 搜索框
        EditText etSearch = new EditText(ctx);
        etSearch.setHint("按名称或 MAC 过滤");
        etSearch.setTextSize(13);
        etSearch.setTextColor(TEXT);
        etSearch.setHintTextColor(Color.parseColor("#94A3B8"));
        etSearch.setSingleLine(true);
        etSearch.setPadding(dp(12), dp(9), dp(12), dp(9));
        etSearch.setBackground(rounded(Color.parseColor("#F8FAFC"), LINE, dp(10)));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(Locale.US);
                refreshList();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        root.addView(etSearch, slp);

        // 工具行（数量 + 显示无名设备）
        LinearLayout subRow = hbox();
        subRow.setPadding(0, dp(8), 0, dp(4));
        tvCount = new TextView(ctx);
        tvCount.setText("正在搜索附近设备...");
        tvCount.setTextColor(SUB);
        tvCount.setTextSize(11.5f);
        subRow.addView(tvCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        CheckBox cbUnnamed = new CheckBox(ctx);
        cbUnnamed.setText("含无名设备");
        cbUnnamed.setTextSize(11.5f);
        cbUnnamed.setTextColor(SUB);
        cbUnnamed.setButtonTintList(ColorStateList.valueOf(PRIMARY));
        cbUnnamed.setOnCheckedChangeListener((btn, checked) -> {
            showUnnamed = checked;
            refreshList();
        });
        subRow.addView(cbUnnamed);
        root.addView(subRow);

        // 设备列表
        ListView lv = new ListView(ctx);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(8));
        lv.setSelector(new ColorDrawable(Color.TRANSPARENT));
        lv.setVerticalScrollBarEnabled(false);
        adapter = new DeviceAdapter();
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= 0 && pos < shown.size()) {
                BluetoothDevice dev = shown.get(pos).device;
                dismiss();
                cb.onDeviceSelected(dev);
            }
        });
        int listH = (int) (ctx.getResources().getDisplayMetrics().heightPixels * 0.48f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH);
        llp.topMargin = dp(4);
        llp.bottomMargin = dp(10);
        root.addView(lv, llp);

        // 底部按钮栏
        LinearLayout foot = hbox();
        btnScanToggle = pillBtn("停止扫描", PRIMARY_SOFT, PRIMARY, v -> {
            if (scanning) {
                scanning = false;
                pbScan.setVisibility(View.INVISIBLE);
                btnScanToggle.setText("重新扫描");
                cb.onStopScan();
            } else {
                allItems.clear();
                refreshList();
                scanning = true;
                pbScan.setVisibility(View.VISIBLE);
                btnScanToggle.setText("停止扫描");
                cb.onRestartScan();
            }
        });
        TextView btnCancel = pillBtn("取消", Color.parseColor("#F1F5F9"), SUB, v -> dismiss());
        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp1.rightMargin = dp(8);
        foot.addView(btnScanToggle, blp1);
        foot.addView(btnCancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(foot);

        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> {
            scanning = false;
            cb.onStopScan();
        });
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.92f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    public void dismiss() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    public void addOrUpdateDevice(BluetoothDevice device, int rssi) {
        if (!isShowing() || device == null) return;
        String addr = device.getAddress();
        String name = device.getName();
        Item it = allItems.get(addr);
        boolean isNew = (it == null);
        if (isNew) {
            it = new Item();
            it.device = device;
            it.addr = addr;
            allItems.put(addr, it);
        }
        if (name != null && !name.isEmpty()) it.name = name;
        it.rssi = rssi;
        refreshList();
    }

    private void refreshList() {
        shown.clear();
        for (Item it : allItems.values()) {
            boolean hasName = it.name != null && !it.name.isEmpty();
            if (!showUnnamed && !hasName) continue;
            if (!filter.isEmpty()) {
                String n = hasName ? it.name.toLowerCase(Locale.US) : "";
                String a = it.addr.toLowerCase(Locale.US);
                if (!n.contains(filter) && !a.contains(filter)) continue;
            }
            shown.add(it);
        }
        // 按信号从强到弱排序
        Collections.sort(shown, (a, b) -> Integer.compare(b.rssi, a.rssi));
        if (tvCount != null) {
            tvCount.setText("已发现 " + shown.size() + " 台设备（按信号强度排序）");
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private class DeviceAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            Item it = shown.get(pos);
            LinearLayout card = hbox();
            card.setBackground(ripple(rounded(Color.parseColor("#F8FAFC"), LINE, dp(12))));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));

            // 左侧圆角徽章
            TextView icon = new TextView(ctx);
            icon.setText("BT");
            icon.setTextSize(11);
            icon.setTypeface(Typeface.DEFAULT_BOLD);
            icon.setTextColor(PRIMARY);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(rounded(PRIMARY_SOFT, 0, dp(10)));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
            ilp.rightMargin = dp(10);
            card.addView(icon, ilp);

            // 中间名称 + MAC
            LinearLayout mid = new LinearLayout(ctx);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(ctx);
            boolean hasName = it.name != null && !it.name.isEmpty();
            tvName.setText(hasName ? it.name : "未命名设备");
            tvName.setTextColor(hasName ? TEXT : SUB);
            tvName.setTextSize(14);
            tvName.setTypeface(Typeface.DEFAULT_BOLD);
            tvName.setSingleLine(true);
            mid.addView(tvName);

            TextView tvAddr = new TextView(ctx);
            tvAddr.setText(it.addr);
            tvAddr.setTextColor(SUB);
            tvAddr.setTextSize(11.5f);
            tvAddr.setTypeface(Typeface.MONOSPACE);
            mid.addView(tvAddr);
            card.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // 右侧 RSSI 信号徽章 + 连接提示
            LinearLayout right = new LinearLayout(ctx);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);

            int bgColor, fgColor;
            if (it.rssi >= -65) { bgColor = OK_SOFT; fgColor = OK; }
            else if (it.rssi >= -82) { bgColor = WARN_SOFT; fgColor = WARN; }
            else { bgColor = WEAK_SOFT; fgColor = WEAK; }

            TextView tvRssi = new TextView(ctx);
            tvRssi.setText(it.rssi + " dBm");
            tvRssi.setTextColor(fgColor);
            tvRssi.setTextSize(10.5f);
            tvRssi.setTypeface(Typeface.DEFAULT_BOLD);
            tvRssi.setPadding(dp(7), dp(2), dp(7), dp(2));
            tvRssi.setBackground(rounded(bgColor, 0, dp(10)));
            right.addView(tvRssi);

            TextView tvAct = new TextView(ctx);
            tvAct.setText("点击连接 ›");
            tvAct.setTextColor(PRIMARY);
            tvAct.setTextSize(10.5f);
            tvAct.setPadding(0, dp(4), 0, 0);
            right.addView(tvAct);

            card.addView(right);
            return card;
        }
    }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private TextView pillBtn(String s, int fill, int color, View.OnClickListener l) {
        TextView b = new TextView(ctx);
        b.setText(s);
        b.setTextColor(color);
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setBackground(ripple(rounded(fill, 0, dp(10))));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#22000000")), content, null);
    }

    private int dp(float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
