package com.qc.blesppdebug;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@SuppressLint("MissingPermission")
public class SppManager {
    public static final String STD_SPP_UUID = "00001101-0000-1000-8000-00805f9b34fb";

    public interface Listener {
        void onLog(String msg);
        void onSppDeviceFound(BluetoothDevice device, int rssi, boolean bonded);
        void onSppScanFinished();
        void onSppStateChanged(boolean connected, String info);
        void onSppDataReceived(byte[] data);
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Listener listener;
    private volatile BluetoothSocket socket;
    private volatile InputStream inStream;
    private volatile OutputStream outStream;
    private volatile boolean connected = false;
    private boolean receiverRegistered = false;

    // SPP 是流式传输，需按协议长度重组成完整帧
    private final ByteArrayOutputStream rxBuf = new ByteArrayOutputStream();

    public SppManager(Context context, BluetoothAdapter adapter, Listener listener) {
        this.context = context;
        this.adapter = adapter;
        this.listener = listener;
    }

    public List<BluetoothDevice> getBondedDevices() {
        List<BluetoothDevice> list = new ArrayList<>();
        if (adapter == null) return list;
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    if (d.getType() != BluetoothDevice.DEVICE_TYPE_LE) {
                        list.add(d);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    /**
     * 尝试从系统已配对的经典/双模蓝牙设备中，匹配出 BLE 设备对应的真实 BR/EDR MAC
     * （BLE 广播地址通常为 RPA 或独立随机地址，无法直接用于 SPP RFCOMM 连接）
     */
    public BluetoothDevice findMatchingClassicDevice(String bleName, String bleAddr) {
        List<BluetoothDevice> bonded = getBondedDevices();
        if (bonded.isEmpty()) return null;

        // 1. 地址直接一致（部分双模芯片 BLE 与 BR/EDR 共用 Public MAC）
        if (bleAddr != null && !bleAddr.isEmpty()) {
            for (BluetoothDevice d : bonded) {
                if (bleAddr.equalsIgnoreCase(d.getAddress())) {
                    return d;
                }
            }
        }

        // 2. 规范化名称完全匹配（去除常见 -LE / _LE / LE / -BLE 后缀）
        String normBle = normalizeName(bleName);
        if (normBle.isEmpty()) return null;
        for (BluetoothDevice d : bonded) {
            if (normBle.equals(normalizeName(d.getName()))) {
                return d;
            }
        }

        // 3. 名称包含匹配（仅在唯一命中时采用，避免多设备误判）
        BluetoothDevice partial = null;
        for (BluetoothDevice d : bonded) {
            String normClassic = normalizeName(d.getName());
            if (normClassic.isEmpty()) continue;
            if (normClassic.contains(normBle) || normBle.contains(normClassic)) {
                if (partial != null) return null;
                partial = d;
            }
        }
        return partial;
    }

    private static String normalizeName(String name) {
        if (name == null) return "";
        String s = name.trim().toLowerCase(java.util.Locale.US);
        s = s.replaceAll("([\\s_-]+)(ble|le)$", "");
        return s.trim();
    }

    public void startScan() {
        if (adapter == null || !adapter.isEnabled()) {
            listener.onLog("[SPP] 蓝牙未开启");
            listener.onSppScanFinished();
            return;
        }
        stopScan();
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(discoveryReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(discoveryReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Exception e) {
            listener.onLog("[SPP] 注册扫描广播失败: " + e.getMessage());
            listener.onSppScanFinished();
            return;
        }
        boolean ok = adapter.startDiscovery();
        if (ok) {
            listener.onLog("[SPP] 开始扫描经典蓝牙设备...");
        } else {
            listener.onLog("[SPP] 启动扫描失败（请检查蓝牙及定位/扫描权限）");
            stopScan();
            listener.onSppScanFinished();
        }
    }

    public void stopScan() {
        if (adapter != null) {
            try {
                if (adapter.isDiscovering()) adapter.cancelDiscovery();
            } catch (Exception ignored) {
            }
        }
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(discoveryReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
    }

    private final BroadcastReceiver discoveryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (dev == null || dev.getType() == BluetoothDevice.DEVICE_TYPE_LE) return;
                short rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
                boolean bonded = dev.getBondState() == BluetoothDevice.BOND_BONDED;
                listener.onSppDeviceFound(dev, rssi, bonded);
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                stopScan();
                listener.onSppScanFinished();
            }
        }
    };

    public boolean isConnected() {
        return connected;
    }

    public void connect(final String mac, final String uuidStr) {
        disconnect();
        if (adapter == null || !adapter.isEnabled()) {
            listener.onLog("[SPP] 蓝牙未开启");
            return;
        }
        new Thread(() -> {
            try {
                BluetoothDevice device = adapter.getRemoteDevice(mac.trim().toUpperCase());
                UUID uuid = UUID.fromString(uuidStr.trim());
                stopScan();
                listener.onLog("[SPP] 正在直连 " + device.getAddress() + " UUID=" + uuid);

                BluetoothSocket sock = null;
                try {
                    sock = device.createRfcommSocketToServiceRecord(uuid);
                    sock.connect();
                } catch (Exception e1) {
                    listener.onLog("[SPP] 安全通道连接失败(" + e1.getMessage() + ")，尝试非安全通道...");
                    try {
                        if (sock != null) sock.close();
                    } catch (Exception ignored) {
                    }
                    sock = device.createInsecureRfcommSocketToServiceRecord(uuid);
                    sock.connect();
                }

                socket = sock;
                inStream = sock.getInputStream();
                outStream = sock.getOutputStream();
                connected = true;
                synchronized (rxBuf) {
                    rxBuf.reset();
                }
                listener.onSppStateChanged(true, "SPP 已连接: " + device.getAddress());
                listener.onLog("[SPP] 连接成功");

                byte[] buf = new byte[1024];
                while (connected) {
                    int n = inStream.read(buf);
                    if (n > 0) {
                        feed(Arrays.copyOf(buf, n));
                    } else if (n < 0) {
                        break;
                    }
                }
            } catch (Exception e) {
                if (connected) {
                    listener.onLog("[SPP] 连接断开: " + e.getMessage());
                } else {
                    listener.onLog("[SPP] 连接失败: " + e.getMessage());
                }
            } finally {
                flushRemain();
                closeInternal();
                listener.onSppStateChanged(false, "SPP 未连接");
            }
        }, "spp-io").start();
    }

    /** 按 header + length(偏移 7~8, 小端) 重组完整帧 */
    private void feed(byte[] data) {
        synchronized (rxBuf) {
            rxBuf.write(data, 0, data.length);
            while (true) {
                byte[] b = rxBuf.toByteArray();
                if (b.length < 9) return;

                // 找到帧头位置
                int start = -1;
                for (int i = 0; i + 1 < b.length; i++) {
                    if (ProtocolFormatter.isKnownHeader(b[i], b[i + 1])) {
                        start = i;
                        break;
                    }
                }
                if (start < 0) {
                    listener.onSppDataReceived(b); // 非协议数据，原样输出
                    rxBuf.reset();
                    return;
                }
                if (start > 0) {
                    listener.onSppDataReceived(Arrays.copyOfRange(b, 0, start));
                    resetWith(b, start);
                    continue;
                }

                int len = (b[7] & 0xFF) | ((b[8] & 0xFF) << 8);
                if (len < 10 || len > 8192) {
                    listener.onSppDataReceived(b); // 长度异常，原样输出避免卡死
                    rxBuf.reset();
                    return;
                }
                if (b.length < len) return; // 未收全，继续等待

                listener.onSppDataReceived(Arrays.copyOfRange(b, 0, len));
                resetWith(b, len);
            }
        }
    }

    private void resetWith(byte[] b, int from) {
        rxBuf.reset();
        if (from < b.length) rxBuf.write(b, from, b.length - from);
    }

    private void flushRemain() {
        synchronized (rxBuf) {
            if (rxBuf.size() > 0) {
                listener.onSppDataReceived(rxBuf.toByteArray());
                rxBuf.reset();
            }
        }
    }

    public boolean send(final byte[] data) {
        if (!connected || outStream == null) {
            listener.onLog("[SPP] 发送失败: SPP 未连接");
            return false;
        }
        new Thread(() -> {
            try {
                outStream.write(data);
                outStream.flush();
            } catch (Exception e) {
                listener.onLog("[SPP] 发送异常: " + e.getMessage());
            }
        }, "spp-tx").start();
        return true;
    }

    public void disconnect() {
        closeInternal();
        listener.onSppStateChanged(false, "SPP 未连接");
    }

    private void closeInternal() {
        connected = false;
        try { if (inStream != null) inStream.close(); } catch (Exception ignored) {}
        try { if (outStream != null) outStream.close(); } catch (Exception ignored) {}
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        inStream = null;
        outStream = null;
        socket = null;
    }
}
