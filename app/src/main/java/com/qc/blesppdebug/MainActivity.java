package com.qc.blesppdebug;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends Activity implements BleManager.Listener, SppManager.Listener {
    private static final int REQ_PERMS = 1001;
    private static final int REQ_SAVE_LOG = 1002;
    private static final int MAX_SCREEN_CHARS = 200_000;

    private enum Tab { BLE, SPP }

    // ---------- 配色 ----------
    private static final int BG = Color.parseColor("#EEF2F6");
    private static final int CARD = Color.WHITE;
    private static final int PRIMARY = Color.parseColor("#4F46E5");
    private static final int PRIMARY_DARK = Color.parseColor("#3730A3");
    private static final int PRIMARY_LIGHT = Color.parseColor("#6366F1");
    private static final int PRIMARY_SOFT = Color.parseColor("#EEF2FF");
    private static final int PRIMARY_TEXT = Color.parseColor("#3730A3");
    private static final int TEXT = Color.parseColor("#0F172A");
    private static final int SUB = Color.parseColor("#64748B");
    private static final int LINE = Color.parseColor("#E2E8F0");
    private static final int OK = Color.parseColor("#16A34A");
    private static final int OK_SOFT = Color.parseColor("#DCFCE7");
    private static final int BAD = Color.parseColor("#DC2626");
    private static final int BAD_SOFT = Color.parseColor("#FEE2E2");

    // ---------- 日志配色（深色面板） ----------
    private static final int L_BG = Color.parseColor("#0B1120");
    private static final int L_BAR = Color.parseColor("#1E293B");
    private static final int L_TIME = Color.parseColor("#64748B");
    private static final int L_SEND = Color.parseColor("#60A5FA");
    private static final int L_RECV = Color.parseColor("#4ADE80");
    private static final int L_PARSE = Color.parseColor("#FBBF24");
    private static final int L_INFO = Color.parseColor("#CBD5E1");
    private static final int L_ERR = Color.parseColor("#F87171");

    private BleManager bleManager;
    private SppManager sppManager;
    private LogStore logStore;
    private CommandStore cmdStore;
    private List<CommandStore.Cmd> commands;
    private UuidStore uuidStore;
    private List<UuidStore.Item> savedUuids;

    private Tab currentTab = Tab.BLE;
    private boolean bleConnected = false;
    private boolean sppConnected = false;
    private String connectedBleName = "";
    private String connectedBleAddr = "";
    private String matchedClassicMac = "";
    private String matchedClassicName = "";
    private String advExtractedMac = "";

    // 顶栏 Tab
    private TextView tabBle, tabSpp;
    private View blePage, sppPage;

    // BLE 页控件
    private TextView tvBleDot, tvBleStatus, tvBleDevInfo, tvBleTarget, tvServicesTitle;
    private LinearLayout servicesContainer;
    private final Set<UUID> expandedServices = new HashSet<>();

    // SPP 页控件
    private TextView tvSppDot, tvSppStatus;
    private View sppBleQuickBox;
    private TextView tvSppBleDevName, tvSppBleDevAddr;
    private EditText etSppMac, etSppUuid;
    private FlowLayout sppUuidFlow;

    // 共享控件
    private View topScrollWrap;
    private ScrollView topScroll;
    private TextView tvCmdTitle, tvSendTarget, btnSendAction, tvLogFile;
    private EditText etHexInput;
    private FlowLayout cmdFlow;
    private TextView tvLog;
    private ScrollView svLog;

    private BleScanDialog scanDialog;
    private SppScanDialog sppScanDialog;

    private final SimpleDateFormat screenTimeFmt = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private final SimpleDateFormat fileTimeFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(PRIMARY_DARK);

        logStore = new LogStore();
        cmdStore = new CommandStore(this);
        commands = cmdStore.load();
        uuidStore = new UuidStore(this);
        savedUuids = uuidStore.load();

        buildUi();
        requestBluetoothPermissions();

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        bleManager = new BleManager(this, adapter, this);
        sppManager = new SppManager(this, adapter, this);

        logInfo("sys", false, "就绪（BLE / SPP 共享日志缓存，点击「保存」可存到任意位置）");
    }

    // =====================================================================
    // UI 构建
    // =====================================================================

    private void buildUi() {
        LinearLayout root = vbox();
        root.setBackgroundColor(BG);

        root.addView(buildHeader());

        // 上半控制区可滚动（连接 + 服务 + 快捷指令），软键盘弹出时自动临时隐藏，把空间全让给日志终端
        MaxHeightScrollView top = new MaxHeightScrollView(this, 0.46f);
        topScroll = top;
        topScrollWrap = top;
        top.setFillViewport(false);
        LinearLayout controls = vbox();
        controls.setPadding(dp(10), dp(8), dp(10), 0);

        blePage = buildBlePage();
        sppPage = buildSppPage();
        controls.addView(blePage);
        controls.addView(sppPage);

        // BLE 与 SPP 共享：自定义快捷指令
        controls.addView(buildCommandCard());

        top.addView(controls);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 共享日志终端（紧贴在发送栏上方，键盘弹出时自动扩展显示最新收发）
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        logLp.setMargins(dp(10), dp(4), dp(10), dp(6));
        root.addView(buildLogCard(), logLp);

        // 最底部固定发送条（始终贴在软键盘正上方）
        root.addView(buildBottomSendBar());

        // 监听软键盘弹出/收起：弹出时临时隐藏上方配置卡片，让日志与输入框同屏显示
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            android.graphics.Rect r = new android.graphics.Rect();
            root.getWindowVisibleDisplayFrame(r);
            int screenH = getResources().getDisplayMetrics().heightPixels;
            boolean keyboardOpen = (screenH - r.height()) > screenH * 0.22f;
            boolean hexFocused = etHexInput != null && etHexInput.hasFocus();
            int targetVis = (keyboardOpen && hexFocused) ? View.GONE : View.VISIBLE;
            if (topScrollWrap != null && topScrollWrap.getVisibility() != targetVis) {
                topScrollWrap.setVisibility(targetVis);
                if (svLog != null) {
                    svLog.post(() -> svLog.fullScroll(ScrollView.FOCUS_DOWN));
                }
            }
        });

        setContentView(root);
        switchTab(Tab.BLE, false);
    }

    /** 渐变顶栏 + 胶囊 Tab 切换 */
    private View buildHeader() {
        LinearLayout header = vbox();
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{PRIMARY_DARK, PRIMARY, PRIMARY_LIGHT});
        header.setBackground(grad);
        header.setElevation(dp(4));

        LinearLayout bar = hbox();
        bar.setPadding(dp(16), dp(12), dp(16), dp(8));

        LinearLayout titleCol = vbox();
        TextView title = new TextView(this);
        title.setText("BT Debug");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        TextView subTitle = new TextView(this);
        subTitle.setText("BLE · SPP 协议调试工具");
        subTitle.setTextColor(Color.parseColor("#C7D2FE"));
        subTitle.setTextSize(11);
        titleCol.addView(subTitle);
        bar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView ver = new TextView(this);
        ver.setText("v1.8");
        ver.setTextColor(Color.parseColor("#E0E7FF"));
        ver.setTextSize(11);
        ver.setTypeface(Typeface.DEFAULT_BOLD);
        ver.setPadding(dp(8), dp(2), dp(8), dp(2));
        ver.setBackground(rounded(Color.parseColor("#33FFFFFF"), 0, dp(10)));
        bar.addView(ver);
        header.addView(bar);

        LinearLayout tabWrap = hbox();
        tabWrap.setPadding(dp(14), dp(2), dp(14), dp(12));

        LinearLayout pill = hbox();
        pill.setPadding(dp(4), dp(4), dp(4), dp(4));
        pill.setBackground(rounded(Color.parseColor("#33000000"), 0, dp(12)));

        tabBle = tabBtn("BLE", v -> switchTab(Tab.BLE, true));
        tabSpp = tabBtn("SPP", v -> switchTab(Tab.SPP, true));
        pill.addView(tabBle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pill.addView(tabSpp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabWrap.addView(pill, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(tabWrap);

        return header;
    }

    private TextView tabBtn(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(8), dp(8), dp(8));
        t.setClickable(true);
        t.setOnClickListener(l);
        return t;
    }

    // ---------------- BLE 页签（类 nRF：连接 + GATT 服务/特征列表） ----------------
    private View buildBlePage() {
        LinearLayout page = vbox();

        // BLE 连接卡片
        LinearLayout connBody = vbox();
        LinearLayout row = hbox();
        tvBleDot = dot();
        row.addView(tvBleDot);
        tvBleStatus = subText("未连接");
        tvBleStatus.setPadding(0, 0, dp(8), 0);
        row.addView(tvBleStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(primaryBtn("扫描连接", v -> showBleScanDialog()));
        row.addView(gap(6));
        row.addView(outlineBtn("断开", v -> bleManager.disconnect()));
        connBody.addView(row);

        tvBleDevInfo = subText("");
        tvBleDevInfo.setTextColor(TEXT);
        tvBleDevInfo.setTextSize(12);
        tvBleDevInfo.setTypeface(Typeface.MONOSPACE);
        tvBleDevInfo.setSingleLine(false);
        tvBleDevInfo.setPadding(0, dp(6), 0, 0);
        tvBleDevInfo.setVisibility(View.GONE);
        connBody.addView(tvBleDevInfo);

        tvBleTarget = subText("当前写特征: 未选择（连接后可在下方服务列表中切换）");
        tvBleTarget.setTextSize(11.5f);
        tvBleTarget.setPadding(0, dp(6), 0, 0);
        connBody.addView(tvBleTarget);
        page.addView(card("BLE 连接", null, connBody, false));

        // GATT 服务列表卡片（可折叠）
        servicesContainer = vbox();
        TextView placeholder = subText("连接 BLE 后将列出所有 GATT 服务与特征");
        placeholder.setPadding(0, dp(4), 0, dp(4));
        servicesContainer.addView(placeholder);

        View svcCard = card("GATT 服务 (0)", null, servicesContainer, true);
        tvServicesTitle = (TextView) svcCard.findViewWithTag("card_title");
        page.addView(svcCard);

        return page;
    }

    private void renderBleServices() {
        servicesContainer.removeAllViews();
        List<BluetoothGattService> list = bleManager != null ? bleManager.getServices() : new ArrayList<>();
        if (tvServicesTitle != null) tvServicesTitle.setText("GATT 服务 (" + list.size() + ")");

        BluetoothGattCharacteristic curWrite = bleManager != null ? bleManager.getSelectedWriteChar() : null;
        if (curWrite != null) {
            tvBleTarget.setText("当前写特征: " + BleManager.shortUuid(curWrite.getUuid())
                    + "  [" + BleManager.propsText(curWrite) + "]");
            tvBleTarget.setTextColor(PRIMARY_TEXT);
        } else {
            tvBleTarget.setText("当前写特征: 未选择");
            tvBleTarget.setTextColor(SUB);
        }

        if (list.isEmpty()) {
            TextView empty = subText(bleConnected ? "正在发现服务..." : "连接 BLE 后将列出所有 GATT 服务与特征");
            empty.setPadding(0, dp(4), 0, dp(4));
            servicesContainer.addView(empty);
            refreshSendUi();
            return;
        }

        for (BluetoothGattService svc : list) {
            final UUID svcUuid = svc.getUuid();
            boolean expanded = expandedServices.contains(svcUuid);

            LinearLayout svcBox = vbox();
            svcBox.setBackground(rounded(Color.parseColor("#F8FAFC"), LINE, dp(10)));
            svcBox.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = dp(6);
            svcBox.setLayoutParams(slp);

            // Service 标题行（点击展开/收起）
            LinearLayout svcHead = hbox();
            TextView arrow = new TextView(this);
            arrow.setText(expanded ? "▾ " : "▸ ");
            arrow.setTextColor(SUB);
            arrow.setTextSize(12);
            svcHead.addView(arrow);

            TextView svcName = new TextView(this);
            svcName.setText("Service " + BleManager.shortUuid(svcUuid));
            svcName.setTextColor(TEXT);
            svcName.setTextSize(12.5f);
            svcName.setTypeface(Typeface.DEFAULT_BOLD);
            svcHead.addView(svcName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView cnt = subText(svc.getCharacteristics().size() + " 特征");
            cnt.setTextSize(11);
            svcHead.addView(cnt);

            svcHead.setClickable(true);
            svcHead.setOnClickListener(v -> {
                if (expandedServices.contains(svcUuid)) expandedServices.remove(svcUuid);
                else expandedServices.add(svcUuid);
                renderBleServices();
            });
            svcBox.addView(svcHead);

            if (expanded) {
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    svcBox.addView(buildCharRow(ch, curWrite));
                }
            }
            servicesContainer.addView(svcBox);
        }
        refreshSendUi();
    }

    private View buildCharRow(final BluetoothGattCharacteristic ch, BluetoothGattCharacteristic curWrite) {
        boolean isSelected = curWrite != null && curWrite.getUuid().equals(ch.getUuid())
                && curWrite.getService().getUuid().equals(ch.getService().getUuid());
        boolean notifyOn = bleManager.isNotifyEnabled(ch.getUuid());

        LinearLayout row = hbox();
        row.setPadding(dp(8), dp(6), dp(4), dp(6));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        row.setLayoutParams(rlp);
        row.setBackground(rounded(isSelected ? PRIMARY_SOFT : Color.WHITE, isSelected ? PRIMARY : LINE, dp(8)));

        LinearLayout info = vbox();
        TextView tvUuid = new TextView(this);
        tvUuid.setText(BleManager.shortUuid(ch.getUuid()));
        tvUuid.setTextColor(isSelected ? PRIMARY_TEXT : TEXT);
        tvUuid.setTextSize(12);
        tvUuid.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        info.addView(tvUuid);

        LinearLayout propsRow = hbox();
        propsRow.setPadding(0, dp(3), 0, 0);
        String propsStr = BleManager.propsText(ch);
        if (!propsStr.isEmpty()) {
            for (String p : propsStr.split("/")) {
                int pBg = Color.parseColor("#F1F5F9"), pFg = SUB;
                if (p.startsWith("W")) { pBg = PRIMARY_SOFT; pFg = PRIMARY_TEXT; }
                else if (p.equals("N") || p.equals("I")) { pBg = OK_SOFT; pFg = OK; }
                TextView badge = new TextView(this);
                badge.setText(p);
                badge.setTextSize(9.5f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(pFg);
                badge.setPadding(dp(5), dp(1), dp(5), dp(1));
                badge.setBackground(rounded(pBg, 0, dp(4)));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.rightMargin = dp(4);
                propsRow.addView(badge, blp);
            }
        }
        info.addView(propsRow);
        row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (BleManager.isReadable(ch)) {
            row.addView(miniBtn("读", Color.WHITE, TEXT, LINE, v -> bleManager.readCharacteristic(ch)));
            row.addView(gap(4));
        }
        if (BleManager.isNotifiable(ch)) {
            row.addView(miniBtn(
                    notifyOn ? "Notify开" : "Notify",
                    notifyOn ? OK_SOFT : Color.WHITE,
                    notifyOn ? OK : SUB,
                    notifyOn ? OK : LINE,
                    v -> bleManager.toggleNotify(ch)));
            row.addView(gap(4));
        }
        if (BleManager.isWritable(ch)) {
            row.addView(miniBtn(
                    isSelected ? "✔ 发送目标" : "设为发送",
                    isSelected ? PRIMARY : PRIMARY_SOFT,
                    isSelected ? Color.WHITE : PRIMARY_TEXT,
                    0,
                    v -> {
                        bleManager.setSelectedWriteChar(ch);
                        renderBleServices();
                    }));
        }
        return row;
    }

    // ---------------- SPP 页签（已连 BLE 设备快捷直连 + 手动连接） ----------------
    private View buildSppPage() {
        LinearLayout page = vbox();
        LinearLayout body = vbox();

        LinearLayout sppRow = hbox();
        tvSppDot = dot();
        sppRow.addView(tvSppDot);
        tvSppStatus = subText("未连接");
        tvSppStatus.setSingleLine(false);
        tvSppStatus.setPadding(0, 0, dp(8), 0);
        sppRow.addView(tvSppStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sppRow.addView(textBtn("扫描", v -> showSppScanDialog()));
        sppRow.addView(gap(6));
        sppRow.addView(primaryBtn("直连", v -> {
            String mac = etSppMac.getText().toString().trim();
            String uuid = etSppUuid.getText().toString().trim();
            if (!uuid.isEmpty()) saveLastSppUuid(uuid);
            sppManager.connect(mac, uuid);
        }));
        sppRow.addView(gap(6));
        sppRow.addView(outlineBtn("断开", v -> sppManager.disconnect()));
        body.addView(sppRow);

        // 已连接的 BLE 设备快捷条（BLE 连接时显示，点击弹窗输入 UUID 连接）
        LinearLayout quick = hbox();
        quick.setBackground(ripple(rounded(PRIMARY_SOFT, PRIMARY, dp(10))));
        quick.setPadding(dp(10), dp(9), dp(10), dp(9));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = dp(10);
        quick.setLayoutParams(qlp);
        quick.setClickable(true);
        quick.setOnClickListener(v -> showSppConnectDialog());

        TextView badge = new TextView(this);
        badge.setText("BLE");
        badge.setTextSize(10);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(Color.WHITE);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(6), dp(3), dp(6), dp(3));
        badge.setBackground(rounded(OK, 0, dp(6)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.rightMargin = dp(8);
        quick.addView(badge, blp);

        LinearLayout devInfo = vbox();
        tvSppBleDevName = new TextView(this);
        tvSppBleDevName.setTextColor(PRIMARY_TEXT);
        tvSppBleDevName.setTextSize(13);
        tvSppBleDevName.setTypeface(Typeface.DEFAULT_BOLD);
        tvSppBleDevName.setSingleLine(true);
        devInfo.addView(tvSppBleDevName);

        tvSppBleDevAddr = new TextView(this);
        tvSppBleDevAddr.setTextColor(SUB);
        tvSppBleDevAddr.setTextSize(11);
        tvSppBleDevAddr.setTypeface(Typeface.MONOSPACE);
        tvSppBleDevAddr.setSingleLine(true);
        devInfo.addView(tvSppBleDevAddr);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.rightMargin = dp(8);
        quick.addView(devInfo, dlp);

        TextView btnQuick = miniBtn("连接 SPP ›", PRIMARY, Color.WHITE, 0, v -> showSppConnectDialog());
        quick.addView(btnQuick);

        quick.setVisibility(View.GONE);
        sppBleQuickBox = quick;
        body.addView(quick);

        etSppMac = input("经典蓝牙 MAC（如 AA:BB:CC:DD:EE:FF）", "");
        body.addView(labeled("MAC", etSppMac));

        String savedUuid = loadLastSppUuid();
        etSppUuid = input("SPP UUID", savedUuid.isEmpty() ? SppManager.STD_SPP_UUID : savedUuid);
        etSppUuid.setTypeface(Typeface.MONOSPACE);
        LinearLayout uuidRow = hbox();
        uuidRow.addView(etSppUuid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        uuidRow.addView(gap(6));
        TextView btnSaveUuid = textBtn("+ 保存", v -> showUuidEditor(-1, etSppUuid.getText().toString().trim(), null));
        uuidRow.addView(btnSaveUuid);
        body.addView(labeled("UUID", uuidRow));

        sppUuidFlow = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams uflp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uflp.topMargin = dp(8);
        body.addView(sppUuidFlow, uflp);
        renderSppUuidChips();

        page.addView(card("SPP 连接", null, body, true));
        return page;
    }

    private void renderSppUuidChips() {
        if (sppUuidFlow == null) return;
        sppUuidFlow.removeAllViews();
        for (int i = 0; i < savedUuids.size(); i++) {
            final int idx = i;
            UuidStore.Item it = savedUuids.get(i);
            TextView chip = miniBtn(it.name, PRIMARY_SOFT, PRIMARY_TEXT, 0, v -> {
                etSppUuid.setText(it.uuid);
                saveLastSppUuid(it.uuid);
                toast("已选用 UUID: " + it.name);
            });
            chip.setOnLongClickListener(v -> {
                showUuidEditor(idx, it.uuid, null);
                return true;
            });
            sppUuidFlow.addView(chip);
        }
    }

    private void showUuidEditor(int index, String presetUuid, Runnable onSaved) {
        boolean edit = index >= 0 && index < savedUuids.size();
        UuidStore.Item src = edit ? savedUuids.get(index) : null;

        LinearLayout box = vbox();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText etName = input("备注名称，如 设备A / 测试-SPP", edit ? src.name : "");
        EditText etUuid = input("请输入完整 SPP UUID", edit ? src.uuid : (presetUuid != null ? presetUuid : ""));
        etUuid.setTypeface(Typeface.MONOSPACE);
        box.addView(labeled("名称", etName));
        box.addView(labeled("UUID", etUuid));

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(edit ? "编辑常用 UUID" : "保存常用 UUID")
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        if (edit) b.setNeutralButton("删除", null);
        AlertDialog dlg = b.create();
        dlg.setOnShowListener(d -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String name = etName.getText().toString().trim();
                String uuid = etUuid.getText().toString().trim();
                if (name.isEmpty()) { toast("请输入名称"); return; }
                try {
                    UUID.fromString(uuid);
                } catch (Exception e) {
                    toast("UUID 格式不正确");
                    return;
                }
                if (edit) {
                    src.name = name;
                    src.uuid = uuid;
                } else {
                    savedUuids.add(new UuidStore.Item(name, uuid));
                }
                uuidStore.save(savedUuids);
                renderSppUuidChips();
                if (onSaved != null) onSaved.run();
                toast("已保存 UUID: " + name);
                dlg.dismiss();
            });
            if (edit) {
                View del = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
                ((TextView) del).setTextColor(BAD);
                del.setOnClickListener(v -> {
                    savedUuids.remove(index);
                    uuidStore.save(savedUuids);
                    renderSppUuidChips();
                    if (onSaved != null) onSaved.run();
                    dlg.dismiss();
                });
            }
        });
        dlg.show();
    }

    /** 计算 BLE 联动 SPP 时的推荐 MAC：已配对经典 MAC > 广播包 0xFF 提取 MAC（与 BLE 地址不同则优先） > BLE 广播地址 */
    private String resolvePreferredSppMac() {
        if (!matchedClassicMac.isEmpty()) return matchedClassicMac;
        if (!advExtractedMac.isEmpty()) {
            return advExtractedMac.equalsIgnoreCase(connectedBleAddr) ? connectedBleAddr : advExtractedMac;
        }
        return connectedBleAddr;
    }

    /** 点击已连接的 BLE 设备后，按优先级填入 MAC，UUID 留空由用户自行填写 */
    private void showSppConnectDialog() {
        updateMatchedClassicDevice();
        String targetMac = resolvePreferredSppMac();
        if (!targetMac.isEmpty()) {
            etSppMac.setText(targetMac);
        }
        String devName = connectedBleName.isEmpty() ? "已连接 BLE 设备" : connectedBleName;
        String sourceHint;
        boolean warn = false;
        if (!matchedClassicMac.isEmpty()) {
            sourceHint = devName + " · 已配对经典 MAC";
        } else if (!advExtractedMac.isEmpty() && !advExtractedMac.equalsIgnoreCase(connectedBleAddr)) {
            sourceHint = devName + " · 广播包 MAC";
        } else if (!advExtractedMac.isEmpty()) {
            sourceHint = devName + " · 广播地址";
        } else {
            sourceHint = devName + " · BLE 地址（连不上请点扫描经典）";
            warn = true;
        }
        showSppConnectDialog(sourceHint, targetMac, true, true, warn);
    }

    /** 弹窗确认/修改 MAC 与 SPP UUID 并发起连接 */
    private void showSppConnectDialog(String devTitle, String defaultMac, boolean blankIfUnsaved, boolean showExtraBtns, boolean warnTitle) {
        String savedUuid = loadLastSppUuid();
        String defaultUuid = !savedUuid.isEmpty()
                ? savedUuid
                : (blankIfUnsaved ? "" : etSppUuid.getText().toString().trim());

        LinearLayout box = vbox();
        box.setPadding(dp(20), dp(10), dp(20), 0);

        TextView tvDev = subText(devTitle);
        tvDev.setSingleLine(false);
        tvDev.setTextColor(warnTitle ? BAD : PRIMARY_TEXT);
        tvDev.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(tvDev);

        EditText etMacDlg = input("请输入经典蓝牙 MAC", defaultMac);
        etMacDlg.setTypeface(Typeface.MONOSPACE);
        box.addView(labeled("MAC", etMacDlg));

        EditText etUuidDlg = input("请输入 SPP UUID", defaultUuid);
        etUuidDlg.setTypeface(Typeface.MONOSPACE);
        box.addView(labeled("UUID", etUuidDlg));
        if (!defaultMac.isEmpty() && defaultUuid.isEmpty()) {
            etUuidDlg.requestFocus();
        }

        // 已保存的常用 UUID 快捷选择区（支持在弹窗内一键选用或新增保存）
        FlowLayout dlgUuidFlow = new FlowLayout(this, dp(6), dp(6));
        LinearLayout.LayoutParams dflp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dflp.topMargin = dp(8);
        box.addView(dlgUuidFlow, dflp);

        final Runnable[] refreshDlgUuids = new Runnable[1];
        refreshDlgUuids[0] = () -> {
            dlgUuidFlow.removeAllViews();
            for (int i = 0; i < savedUuids.size(); i++) {
                final int idx = i;
                UuidStore.Item it = savedUuids.get(i);
                TextView chip = miniBtn(it.name, PRIMARY_SOFT, PRIMARY_TEXT, 0, v -> etUuidDlg.setText(it.uuid));
                chip.setOnLongClickListener(v -> {
                    showUuidEditor(idx, it.uuid, refreshDlgUuids[0]);
                    return true;
                });
                dlgUuidFlow.addView(chip);
            }
            dlgUuidFlow.addView(miniBtn("+ 保存当前UUID", Color.parseColor("#F1F5F9"), PRIMARY, LINE,
                    v -> showUuidEditor(-1, etUuidDlg.getText().toString().trim(), refreshDlgUuids[0])));
        };
        refreshDlgUuids[0].run();

        LinearLayout quickActionRow = hbox();
        quickActionRow.setGravity(Gravity.END);
        quickActionRow.setPadding(0, dp(8), 0, 0);
        if (showExtraBtns && !connectedBleAddr.isEmpty() && !connectedBleAddr.equalsIgnoreCase(defaultMac)) {
            quickActionRow.addView(miniBtn("用BLE地址", Color.parseColor("#F1F5F9"), SUB, LINE,
                    v -> etMacDlg.setText(connectedBleAddr)));
            quickActionRow.addView(gap(6));
        }
        TextView btnPickClassic = showExtraBtns
                ? miniBtn("扫描经典", Color.parseColor("#F1F5F9"), TEXT, LINE, null)
                : null;
        if (btnPickClassic != null) {
            quickActionRow.addView(btnPickClassic);
        }
        if (quickActionRow.getChildCount() > 0) {
            box.addView(quickActionRow);
        }

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("连接 SPP")
                .setView(box)
                .setPositiveButton("连接", null)
                .setNegativeButton("取消", null)
                .create();
        if (btnPickClassic != null) {
            btnPickClassic.setOnClickListener(v -> {
                dlg.dismiss();
                showSppScanDialog();
            });
        }
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String mac = etMacDlg.getText().toString().trim();
            String uuid = etUuidDlg.getText().toString().trim();
            if (mac.isEmpty()) { toast("请输入经典蓝牙 MAC 地址"); return; }
            try {
                UUID.fromString(uuid);
            } catch (Exception e) {
                toast("UUID 格式不正确");
                return;
            }
            etSppMac.setText(mac);
            etSppUuid.setText(uuid);
            saveLastSppUuid(uuid);
            dlg.dismiss();
            sppManager.connect(mac, uuid);
        }));
        dlg.show();
    }

    private String loadLastSppUuid() {
        return uuidStore != null ? uuidStore.loadLast() : "";
    }

    private void saveLastSppUuid(String uuid) {
        if (uuidStore != null) uuidStore.saveLast(uuid);
    }

    @SuppressLint("MissingPermission")
    private void updateMatchedClassicDevice() {
        matchedClassicMac = "";
        matchedClassicName = "";
        advExtractedMac = "";
        if (!bleConnected) return;
        if (bleManager != null) {
            advExtractedMac = bleManager.getConnectedAdvMac();
        }
        if (sppManager == null) return;
        BluetoothDevice classic = sppManager.findMatchingClassicDevice(connectedBleName, connectedBleAddr);
        if (classic != null && classic.getAddress() != null) {
            matchedClassicMac = classic.getAddress();
            String n = classic.getName();
            matchedClassicName = (n != null && !n.isEmpty()) ? n : connectedBleName;
        }
    }

    private void refreshSppBleQuickBox() {
        if (sppBleQuickBox == null) return;
        if (bleConnected) {
            sppBleQuickBox.setVisibility(View.VISIBLE);
            tvSppBleDevName.setText(connectedBleName.isEmpty() ? "已连接 BLE 设备" : connectedBleName);
            if (!matchedClassicMac.isEmpty()) {
                tvSppBleDevAddr.setText(matchedClassicMac + " (已配对)");
            } else if (!advExtractedMac.isEmpty() && !advExtractedMac.equalsIgnoreCase(connectedBleAddr)) {
                tvSppBleDevAddr.setText(advExtractedMac + " (广播包)");
            } else {
                tvSppBleDevAddr.setText(connectedBleAddr);
            }
        } else {
            sppBleQuickBox.setVisibility(View.GONE);
        }
    }

    // ---------------- 共享：自定义快捷指令卡片 ----------------
    private View buildCommandCard() {
        LinearLayout body = vbox();
        cmdFlow = new FlowLayout(this, dp(8), dp(8));
        body.addView(cmdFlow);

        TextView hint = subText("BLE / SPP 共享 · 点击按当前页签发送 · 长按编辑/删除");
        hint.setTextSize(11);
        hint.setPadding(0, dp(8), 0, 0);
        body.addView(hint);

        LinearLayout actions = hbox();
        actions.addView(textBtn("+ 添加", v -> showCmdEditor(-1)));
        actions.addView(gap(6));
        actions.addView(dangerTextBtn("全部删除", v -> confirmClearCommands()));

        View c = card("快捷指令", actions, body, true);
        tvCmdTitle = (TextView) c.findViewWithTag("card_title");
        renderCommands();
        return c;
    }

    private void renderCommands() {
        cmdFlow.removeAllViews();
        if (commands.isEmpty()) {
            TextView empty = subText("暂无指令，点右上角「+ 添加」");
            empty.setPadding(0, dp(6), 0, dp(6));
            cmdFlow.addView(empty);
        }
        for (int i = 0; i < commands.size(); i++) {
            final int idx = i;
            CommandStore.Cmd c = commands.get(i);
            TextView chip = new TextView(this);
            chip.setText(c.name);
            chip.setTextSize(13);
            chip.setTextColor(PRIMARY_TEXT);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            chip.setBackground(ripple(rounded(PRIMARY_SOFT, 0, dp(18))));
            chip.setOnClickListener(v -> {
                etHexInput.setText(c.hex);
                sendHex(c.hex, c.name);
            });
            chip.setOnLongClickListener(v -> {
                showCmdEditor(idx);
                return true;
            });
            cmdFlow.addView(chip);
        }
        if (tvCmdTitle != null) tvCmdTitle.setText("快捷指令 (" + commands.size() + ")");
    }

    private void showCmdEditor(int index) {
        boolean edit = index >= 0;
        CommandStore.Cmd src = edit ? commands.get(index) : null;

        LinearLayout box = vbox();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText etName = input("按钮名称，如 心跳 Ping", edit ? src.name : "");
        EditText etHex = input("完整 HEX 帧", edit ? src.hex : "55 AA 00 00 00 ");
        etHex.setTypeface(Typeface.MONOSPACE);
        etHex.setSingleLine(false);
        etHex.setMinLines(2);
        etHex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        box.addView(labeled("名称", etName));
        box.addView(labeled("HEX", etHex));

        TextView fix = textBtn("自动修正 长度+校验");
        fix.setOnClickListener(v -> {
            String fixed = CommandStore.fixFrame(etHex.getText().toString());
            if (fixed == null) toast("帧长度至少 10 字节");
            else etHex.setText(fixed);
        });
        LinearLayout fixRow = hbox();
        fixRow.setGravity(Gravity.END);
        fixRow.setPadding(0, dp(6), 0, 0);
        fixRow.addView(fix);
        box.addView(fixRow);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(edit ? "编辑指令" : "添加指令")
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        if (edit) b.setNeutralButton("删除", null);
        AlertDialog dlg = b.create();
        dlg.setOnShowListener(d -> {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String name = etName.getText().toString().trim();
                byte[] bytes = HexUtil.hexToBytes(etHex.getText().toString().trim());
                if (name.isEmpty()) { toast("请输入名称"); return; }
                if (bytes == null || bytes.length == 0) { toast("HEX 格式错误"); return; }
                String norm = HexUtil.bytesToHex(bytes);
                if (edit) { src.name = name; src.hex = norm; }
                else commands.add(new CommandStore.Cmd(name, norm));
                cmdStore.save(commands);
                renderCommands();
                dlg.dismiss();
            });
            if (edit) {
                View del = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
                ((TextView) del).setTextColor(BAD);
                del.setOnClickListener(v -> {
                    commands.remove(index);
                    cmdStore.save(commands);
                    renderCommands();
                    dlg.dismiss();
                });
            }
        });
        dlg.show();
    }

    private void confirmClearCommands() {
        new AlertDialog.Builder(this)
                .setTitle("全部删除")
                .setMessage("确定删除全部 " + commands.size() + " 条快捷指令？")
                .setPositiveButton("全部删除", (d, w) -> {
                    commands.clear();
                    cmdStore.save(commands);
                    renderCommands();
                })
                .setNeutralButton("恢复默认", (d, w) -> {
                    commands = CommandStore.defaults();
                    cmdStore.save(commands);
                    renderCommands();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 共享：底部固定发送栏（紧贴软键盘上方） ----------------
    private View buildBottomSendBar() {
        LinearLayout bar = vbox();
        bar.setBackgroundColor(CARD);
        bar.setElevation(dp(8));
        bar.setPadding(dp(12), dp(8), dp(12), dp(10));

        tvSendTarget = subText("");
        tvSendTarget.setTextSize(11);
        tvSendTarget.setTextColor(PRIMARY_TEXT);
        bar.addView(tvSendTarget);

        LinearLayout row = hbox();
        row.setPadding(0, dp(5), 0, 0);
        etHexInput = input("输入 HEX 指令...", "55 AA 00 00 00 00 01 0A 00 0A");
        etHexInput.setTypeface(Typeface.MONOSPACE);
        etHexInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && svLog != null) {
                svLog.postDelayed(() -> svLog.fullScroll(ScrollView.FOCUS_DOWN), 180);
            }
        });
        btnSendAction = primaryBtn("BLE 发送", v -> sendHex(etHexInput.getText().toString(), null));
        row.addView(etHexInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(gap(8));
        row.addView(btnSendAction);
        bar.addView(row);

        return bar;
    }

    // ---------------- 共享：深色日志终端 ----------------
    private View buildLogCard() {
        LinearLayout card = vbox();
        card.setBackground(rounded(L_BG, 0, dp(16)));
        card.setElevation(dp(3));
        card.setClipToOutline(true);

        LinearLayout head = hbox();
        head.setBackgroundColor(L_BAR);
        head.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout titles = vbox();
        TextView t = new TextView(this);
        t.setText("终端日志");
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(t);
        tvLogFile = new TextView(this);
        tvLogFile.setTextColor(Color.parseColor("#94A3B8"));
        tvLogFile.setTextSize(10.5f);
        tvLogFile.setText("缓存 0 条");
        titles.addView(tvLogFile);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(darkBtn("清空", v -> {
            tvLog.setText("");
            logStore.clear();
            refreshLogCount();
        }));
        head.addView(gap(6));
        TextView save = darkBtn("保存…", v -> saveLogAs());
        save.setBackground(ripple(rounded(PRIMARY, 0, dp(8))));
        save.setTextColor(Color.WHITE);
        head.addView(save);
        card.addView(head);

        svLog = new ScrollView(this);
        svLog.setPadding(dp(12), 0, dp(12), 0);
        tvLog = new TextView(this);
        tvLog.setTextColor(L_INFO);
        tvLog.setTypeface(Typeface.MONOSPACE);
        tvLog.setTextSize(10.5f);
        tvLog.setLineSpacing(dp(2), 1f);
        tvLog.setPadding(0, dp(8), 0, dp(10));
        tvLog.setTextIsSelectable(true);
        svLog.addView(tvLog);
        card.addView(svLog, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return card;
    }

    // =====================================================================
    // Tab 与发送控制
    // =====================================================================

    private void switchTab(Tab tab, boolean logIt) {
        currentTab = tab;
        blePage.setVisibility(tab == Tab.BLE ? View.VISIBLE : View.GONE);
        sppPage.setVisibility(tab == Tab.SPP ? View.VISIBLE : View.GONE);
        refreshTabUi();
        refreshSendUi();
        if (logIt) logInfo("sys", false, "切换到 " + tab.name() + " 页面");
    }

    private void refreshTabUi() {
        styleTab(tabBle, "BLE", currentTab == Tab.BLE, bleConnected);
        styleTab(tabSpp, "SPP", currentTab == Tab.SPP, sppConnected);
        if (tvBleDot != null) tvBleDot.setTextColor(bleConnected ? OK : BAD);
        if (tvSppDot != null) tvSppDot.setTextColor(sppConnected ? OK : BAD);
    }

    private void styleTab(TextView v, String name, boolean selected, boolean linkUp) {
        v.setText(name + (linkUp ? "  ● 已连" : "  ○ 未连"));
        if (selected) {
            v.setBackground(rounded(Color.WHITE, 0, dp(9)));
            v.setTextColor(PRIMARY);
            v.setElevation(dp(2));
        } else {
            v.setBackground(ripple(rounded(Color.TRANSPARENT, 0, dp(9))));
            v.setTextColor(Color.parseColor("#E0E7FF"));
            v.setElevation(0);
        }
    }

    private void refreshSendUi() {
        if (btnSendAction == null) return;
        if (currentTab == Tab.BLE) {
            btnSendAction.setText("BLE 发送");
            BluetoothGattCharacteristic ch = bleManager != null ? bleManager.getSelectedWriteChar() : null;
            tvSendTarget.setText(ch != null
                    ? "当前目标: BLE → " + BleManager.shortUuid(ch.getUuid())
                    : "当前目标: BLE（请先连接并在服务列表选择写特征）");
        } else {
            btnSendAction.setText("SPP 发送");
            tvSendTarget.setText(sppConnected
                    ? "当前目标: SPP → " + etSppMac.getText().toString().trim()
                    : "当前目标: SPP（未连接）");
        }
    }

    private void sendHex(String hex, String cmdName) {
        byte[] bytes = HexUtil.hexToBytes(hex);
        if (bytes == null || bytes.length == 0) {
            toast("HEX 格式错误");
            return;
        }
        if (currentTab == Tab.BLE) {
            BluetoothGattCharacteristic ch = bleManager.getSelectedWriteChar();
            if (bleManager.send(bytes)) {
                String tag = ch != null ? (" [" + BleManager.shortUuid(ch.getUuid()) + "]") : "";
                logFrame("ble send:", true, bytes, (cmdName != null ? cmdName : "") + tag);
            }
        } else {
            if (sppManager.send(bytes)) {
                logFrame("spp send:", true, bytes, cmdName);
            }
        }
    }

    // =====================================================================
    // 日志另存为 & 格式化输出
    // =====================================================================

    private void saveLogAs() {
        if (logStore.isEmpty()) {
            toast("当前没有可保存的日志");
            return;
        }
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("text/plain");
        it.putExtra(Intent.EXTRA_TITLE, LogStore.makeFileName());
        try {
            startActivityForResult(it, REQ_SAVE_LOG);
        } catch (Exception e) {
            logInfo("sys", true, "无法打开文件选择器: " + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SAVE_LOG || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IllegalStateException("无法打开目标文件");
            long n = logStore.writeTo(out);
            logInfo("sys", false, "日志已保存 (" + n + " 字节): " + uri.getLastPathSegment());
            toast("日志已保存");
        } catch (Exception e) {
            logInfo("sys", true, "保存失败: " + e.getMessage());
        }
    }

    private void refreshLogCount() {
        if (tvLogFile != null) {
            tvLogFile.setText("BLE · SPP 共享缓存 · " + logStore.getEntryCount() + " 条");
        }
    }

    private void logInfo(String src, boolean err, String msg) {
        Date now = new Date();
        String label = src + (err ? " error: " : " info: ");
        String screenTime = "[" + screenTimeFmt.format(now) + "] ";

        SpannableString sp = new SpannableString(screenTime + label + msg + "\n");
        sp.setSpan(new ForegroundColorSpan(L_TIME), 0, screenTime.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(err ? L_ERR : L_INFO), screenTime.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        appendScreen(sp);

        logStore.append("[" + fileTimeFmt.format(now) + "] " + label + msg + "\n");
        refreshLogCount();
    }

    private void logFrame(String label, boolean isSend, byte[] data, String note) {
        Date now = new Date();
        String screenTime = "[" + screenTimeFmt.format(now) + "] ";
        String fileTime = "[" + fileTimeFmt.format(now) + "] ";

        String head = label + " " + data.length + "B";
        String parse = ProtocolFormatter.summary(data);
        StringBuilder extra = new StringBuilder();
        if (note != null && !note.trim().isEmpty()) extra.append(" | ").append(note.trim());
        if (parse != null) extra.append(" | ").append(parse);

        int color = isSend ? L_SEND : L_RECV;
        int dumpColor = isSend ? Color.parseColor("#93C5FD") : Color.parseColor("#86EFAC");
        String screenDump = ProtocolFormatter.hexDump(data, "    ");
        String text = screenTime + head + extra + "\n" + screenDump + "\n\n";

        SpannableString sp = new SpannableString(text);
        int a = screenTime.length();
        int b = a + head.length();
        int c = b + extra.length();
        sp.setSpan(new ForegroundColorSpan(L_TIME), 0, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(color), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (c > b) {
            boolean bad = parse != null && (parse.contains("ERR") || parse.contains("不符"));
            sp.setSpan(new ForegroundColorSpan(bad ? L_ERR : L_PARSE), b, c, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sp.setSpan(new ForegroundColorSpan(dumpColor), c, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        appendScreen(sp);

        logStore.append(fileTime + head + extra + "\n" + ProtocolFormatter.hexDump(data, "    ") + "\n\n");
        refreshLogCount();
    }

    private static String pad(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(' ');
        return sb.toString();
    }

    private void appendScreen(CharSequence cs) {
        if (tvLog.length() > MAX_SCREEN_CHARS) {
            CharSequence old = tvLog.getText();
            tvLog.setText(old.subSequence(old.length() - MAX_SCREEN_CHARS / 2, old.length()));
        }
        tvLog.append(cs);
        svLog.post(() -> svLog.fullScroll(ScrollView.FOCUS_DOWN));
    }

    // =====================================================================
    // 蓝牙回调
    // =====================================================================

    @Override
    public void onLog(String msg) {
        runOnUiThread(() -> {
            String src = msg.startsWith("[SPP") ? "spp" : (msg.startsWith("[BLE") ? "ble" : "sys");
            String body = msg.replaceFirst("^\\[(BLE|SPP)[^]]*]\\s*", "");
            boolean err = body.contains("失败") || body.contains("异常") || body.contains("断开");
            logInfo(src, err, body);
        });
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onBleDeviceFound(BluetoothDevice device, int rssi) {
        runOnUiThread(() -> {
            if (scanDialog != null && scanDialog.isShowing()) {
                scanDialog.addOrUpdateDevice(device, rssi);
            }
        });
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onBleStateChanged(boolean connected, String info) {
        runOnUiThread(() -> {
            bleConnected = connected;
            if (connected) {
                BluetoothDevice dev = bleManager != null ? bleManager.getConnectedDevice() : null;
                if (dev != null) {
                    String n = dev.getName();
                    connectedBleName = (n != null && !n.isEmpty()) ? n : "BLE 设备";
                    connectedBleAddr = dev.getAddress() != null ? dev.getAddress() : "";
                }
                updateMatchedClassicDevice();
                String preferred = resolvePreferredSppMac();
                if (!preferred.isEmpty() && etSppMac != null && etSppMac.getText().toString().trim().isEmpty()) {
                    etSppMac.setText(preferred);
                }
                tvBleStatus.setText("已连接");
                if (tvBleDevInfo != null) {
                    tvBleDevInfo.setText(connectedBleName + "  " + connectedBleAddr);
                    tvBleDevInfo.setVisibility(View.VISIBLE);
                }
            } else {
                connectedBleName = "";
                connectedBleAddr = "";
                matchedClassicMac = "";
                matchedClassicName = "";
                advExtractedMac = "";
                tvBleStatus.setText(info);
                if (tvBleDevInfo != null) {
                    tvBleDevInfo.setText("");
                    tvBleDevInfo.setVisibility(View.GONE);
                }
            }
            refreshTabUi();
            refreshSendUi();
            refreshSppBleQuickBox();
        });
    }

    @Override
    public void onBleServicesReady(List<BluetoothGattService> services, BluetoothGattCharacteristic selectedWrite) {
        runOnUiThread(() -> {
            expandedServices.clear();
            // 默认自动展开包含写特征或默认通知特征的服务
            if (selectedWrite != null && selectedWrite.getService() != null) {
                expandedServices.add(selectedWrite.getService().getUuid());
            }
            for (BluetoothGattService svc : services) {
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    if (BleManager.UUID_DEFAULT_NOTIFY.equals(ch.getUuid())) {
                        expandedServices.add(svc.getUuid());
                    }
                }
            }
            renderBleServices();
        });
    }

    @Override
    public void onBleNotifyStateChanged() {
        runOnUiThread(this::renderBleServices);
    }

    @Override
    public void onBleDataReceived(UUID charUuid, byte[] data) {
        runOnUiThread(() -> logFrame("ble receive:", false, data, "[" + BleManager.shortUuid(charUuid) + "]"));
    }

    @Override
    public void onSppDeviceFound(BluetoothDevice device, int rssi, boolean bonded) {
        runOnUiThread(() -> {
            if (sppScanDialog != null && sppScanDialog.isShowing()) {
                sppScanDialog.addOrUpdateDevice(device, rssi, bonded);
            }
        });
    }

    @Override
    public void onSppScanFinished() {
        runOnUiThread(() -> {
            if (sppScanDialog != null && sppScanDialog.isShowing()) {
                sppScanDialog.onScanFinished();
            }
        });
    }

    @Override
    public void onSppStateChanged(boolean connected, String info) {
        runOnUiThread(() -> {
            sppConnected = connected;
            tvSppStatus.setText(info.replace("SPP ", ""));
            refreshTabUi();
            refreshSendUi();
        });
    }

    @Override
    public void onSppDataReceived(byte[] data) {
        runOnUiThread(() -> logFrame("spp receive:", false, data, null));
    }

    private void showBleScanDialog() {
        if (scanDialog != null) scanDialog.dismiss();
        scanDialog = new BleScanDialog(this, new BleScanDialog.Callback() {
            @SuppressLint("MissingPermission")
            @Override
            public void onDeviceSelected(BluetoothDevice device) {
                String n = device.getName();
                connectedBleName = (n != null && !n.isEmpty()) ? n : "BLE 设备";
                connectedBleAddr = device.getAddress();
                bleManager.connect(device);
            }

            @Override
            public void onRestartScan() {
                bleManager.startScan();
            }

            @Override
            public void onStopScan() {
                bleManager.stopScan();
            }
        });
        scanDialog.show();
        bleManager.startScan();
    }

    private void showSppScanDialog() {
        if (sppScanDialog != null) sppScanDialog.dismiss();
        sppScanDialog = new SppScanDialog(this, new SppScanDialog.Callback() {
            @SuppressLint("MissingPermission")
            @Override
            public void onDeviceSelected(BluetoothDevice device) {
                String n = device.getName();
                String addr = device.getAddress();
                String title = ((n != null && !n.isEmpty()) ? n : "经典蓝牙设备") + " (" + addr + ")";
                etSppMac.setText(addr);
                showSppConnectDialog(title, addr, true, false, false);
            }

            @Override
            public void onRestartScan() {
                sppManager.startScan();
            }

            @Override
            public void onStopScan() {
                sppManager.stopScan();
            }
        });
        sppScanDialog.show(sppManager.getBondedDevices());
        sppManager.startScan();
    }

    private void requestBluetoothPermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_SCAN);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    // =====================================================================
    // UI 组件工具
    // =====================================================================

    private View card(String title, View actions, View body, boolean collapsible) {
        LinearLayout card = vbox();
        card.setBackground(rounded(CARD, 0, dp(16)));
        card.setElevation(dp(2));
        card.setPadding(dp(14), dp(11), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);

        LinearLayout head = hbox();
        TextView arrow = new TextView(this);
        arrow.setTextColor(SUB);
        arrow.setTextSize(13);
        arrow.setText(collapsible ? "▾" : "");
        arrow.setPadding(0, 0, collapsible ? dp(6) : 0, 0);
        head.addView(arrow);

        TextView t = new TextView(this);
        t.setTag("card_title");
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (actions != null) head.addView(actions);
        head.setMinimumHeight(dp(30));
        card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        card.addView(body, blp);

        if (collapsible) {
            View.OnClickListener toggle = v -> {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▾" : "▸");
            };
            arrow.setOnClickListener(toggle);
            t.setOnClickListener(toggle);
        }
        return card;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private View gap(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(w), 1));
        return v;
    }

    private TextView dot() {
        TextView t = new TextView(this);
        t.setText("●");
        t.setTextSize(12);
        t.setTextColor(BAD);
        t.setPadding(0, 0, dp(6), 0);
        return t;
    }

    private TextView subText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(SUB);
        t.setTextSize(12.5f);
        t.setSingleLine(true);
        return t;
    }

    private EditText input(String hint, String text) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(text);
        et.setTextSize(13);
        et.setTextColor(TEXT);
        et.setHintTextColor(Color.parseColor("#9CA3AF"));
        et.setSingleLine(true);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        et.setBackground(rounded(Color.parseColor("#F9FAFB"), LINE, dp(8)));
        return et;
    }

    private View labeled(String label, View field) {
        LinearLayout row = hbox();
        row.setPadding(0, dp(8), 0, 0);
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(SUB);
        l.setTextSize(12);
        l.setMinWidth(dp(44));
        row.addView(l);
        row.addView(field, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private TextView primaryBtn(String s, View.OnClickListener l) {
        TextView b = baseBtn(s, l);
        b.setTextColor(Color.WHITE);
        b.setBackground(ripple(rounded(PRIMARY, 0, dp(8))));
        return b;
    }

    private TextView outlineBtn(String s, View.OnClickListener l) {
        TextView b = baseBtn(s, l);
        b.setTextColor(TEXT);
        b.setBackground(ripple(rounded(Color.WHITE, Color.parseColor("#D1D5DB"), dp(8))));
        return b;
    }

    private TextView textBtn(String s) {
        TextView b = baseBtn(s, null);
        b.setTextColor(PRIMARY);
        b.setBackground(ripple(rounded(PRIMARY_SOFT, 0, dp(8))));
        return b;
    }

    private TextView textBtn(String s, View.OnClickListener l) {
        TextView b = textBtn(s);
        b.setOnClickListener(l);
        return b;
    }

    private TextView dangerTextBtn(String s, View.OnClickListener l) {
        TextView b = baseBtn(s, l);
        b.setTextColor(BAD);
        b.setBackground(ripple(rounded(BAD_SOFT, 0, dp(8))));
        return b;
    }

    private TextView darkBtn(String s, View.OnClickListener l) {
        TextView b = baseBtn(s, l);
        b.setTextColor(L_INFO);
        b.setTextSize(12);
        b.setBackground(ripple(rounded(Color.parseColor("#1E293B"), Color.parseColor("#334155"), dp(8))));
        return b;
    }

    private TextView miniBtn(String s, int fill, int textColor, int stroke, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(s);
        b.setTextSize(11);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(textColor);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), dp(5), dp(8), dp(5));
        b.setBackground(ripple(rounded(fill, stroke, dp(6))));
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private TextView baseBtn(String s, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(s);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(7), dp(14), dp(7));
        b.setClickable(true);
        if (l != null) b.setOnClickListener(l);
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
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33000000")), content, null);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static class MaxHeightScrollView extends ScrollView {
        private final float ratio;

        MaxHeightScrollView(Context c, float ratio) {
            super(c);
            this.ratio = ratio;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int screenH = getResources().getDisplayMetrics().heightPixels;
            int availH = MeasureSpec.getSize(heightMeasureSpec);
            int max = (int) (screenH * ratio);
            // 软键盘弹出时 availH 会变小，优先按当前剩余窗口高度留出合理空间，避免输入框被遮挡
            if (availH > 0 && availH < screenH * 0.72f) {
                max = Math.max(availH - (int) (88 * getResources().getDisplayMetrics().density), (int) (availH * 0.78f));
            } else if (availH > 0) {
                max = Math.min(max, availH);
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(Math.max(max, 0), MeasureSpec.AT_MOST));
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (scanDialog != null) scanDialog.dismiss();
        if (sppScanDialog != null) sppScanDialog.dismiss();
        if (bleManager != null) bleManager.disconnect();
        if (sppManager != null) {
            sppManager.stopScan();
            sppManager.disconnect();
        }
    }
}
