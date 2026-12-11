package com.qc.blesppdebug;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Build;
import android.os.ParcelUuid;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@SuppressLint("MissingPermission")
public class BleManager {
    public static final UUID UUID_DEFAULT_WRITE = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");
    public static final UUID UUID_DEFAULT_NOTIFY = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public interface Listener {
        void onLog(String msg);
        void onBleDeviceFound(BluetoothDevice device, int rssi);
        void onBleStateChanged(boolean connected, String info);
        void onBleServicesReady(List<BluetoothGattService> services, BluetoothGattCharacteristic selectedWrite);
        void onBleNotifyStateChanged();
        void onBleDataReceived(UUID charUuid, byte[] data);
    }

    private final Context context;
    private final BluetoothAdapter adapter;
    private final Listener listener;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothDevice connectedDevice;
    private BluetoothGattCharacteristic selectedWriteChar;
    private List<BluetoothGattService> services = new ArrayList<>();
    private final Set<UUID> notifyEnabledUuids = new HashSet<>();
    private final Map<String, ScanRecord> scanRecords = new HashMap<>();
    private boolean scanning = false;
    private boolean connected = false;

    public BleManager(Context context, BluetoothAdapter adapter, Listener listener) {
        this.context = context;
        this.adapter = adapter;
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected;
    }

    public BluetoothDevice getConnectedDevice() {
        return connected ? connectedDevice : null;
    }

    /**
     * 尝试从当前已连接 BLE 设备的原始广播包 AD Type 0xFF (Manufacturer Specific Data)
     * 中提取前 6 字节作为候选 MAC（过滤全 00 / 全 FF）
     */
    public String getConnectedAdvMac() {
        if (!connected || connectedDevice == null) return "";
        ScanRecord rec = scanRecords.get(connectedDevice.getAddress());
        if (rec == null || rec.getBytes() == null) return "";
        byte[] raw = rec.getBytes();
        int i = 0;
        while (i < raw.length) {
            int len = raw[i] & 0xFF;
            if (len == 0 || i + len >= raw.length) break;
            int type = raw[i + 1] & 0xFF;
            if (type == 0xFF && len - 1 >= 6) {
                int p = i + 2;
                boolean allZero = true, allFf = true;
                for (int k = 0; k < 6; k++) {
                    int b = raw[p + k] & 0xFF;
                    if (b != 0x00) allZero = false;
                    if (b != 0xFF) allFf = false;
                }
                if (!allZero && !allFf) {
                    return String.format(Locale.US, "%02X:%02X:%02X:%02X:%02X:%02X",
                            raw[p] & 0xFF, raw[p + 1] & 0xFF, raw[p + 2] & 0xFF,
                            raw[p + 3] & 0xFF, raw[p + 4] & 0xFF, raw[p + 5] & 0xFF);
                }
            }
            i += len + 1;
        }
        return "";
    }

    public List<BluetoothGattService> getServices() {
        return Collections.unmodifiableList(services);
    }

    public BluetoothGattCharacteristic getSelectedWriteChar() {
        return selectedWriteChar;
    }

    public void setSelectedWriteChar(BluetoothGattCharacteristic ch) {
        this.selectedWriteChar = ch;
        if (ch != null) {
            listener.onLog("[BLE] 已切换写入特征: " + shortUuid(ch.getUuid()));
        }
    }

    public boolean isNotifyEnabled(UUID charUuid) {
        return notifyEnabledUuids.contains(charUuid);
    }

    public static String shortUuid(UUID uuid) {
        if (uuid == null) return "";
        String s = uuid.toString().toUpperCase();
        if (s.endsWith("-0000-1000-8000-00805F9B34FB") && s.startsWith("0000")) {
            return "0x" + s.substring(4, 8);
        }
        return s;
    }

    public static boolean isWritable(BluetoothGattCharacteristic ch) {
        int p = ch.getProperties();
        return (p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                || (p & BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE) != 0;
    }

    public static boolean isNotifiable(BluetoothGattCharacteristic ch) {
        int p = ch.getProperties();
        return (p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                || (p & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
    }

    public static boolean isReadable(BluetoothGattCharacteristic ch) {
        return (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0;
    }

    public static String propsText(BluetoothGattCharacteristic ch) {
        int p = ch.getProperties();
        List<String> list = new ArrayList<>();
        if ((p & BluetoothGattCharacteristic.PROPERTY_READ) != 0) list.add("R");
        if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) list.add("W");
        if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) list.add("W_NR");
        if ((p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) list.add("N");
        if ((p & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) list.add("I");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    public void startScan() {
        if (adapter == null || !adapter.isEnabled()) {
            listener.onLog("[BLE] 蓝牙未开启");
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            listener.onLog("[BLE] 无法获取 BLE 扫描器");
            return;
        }
        if (scanning) stopScan();
        scanning = true;
        listener.onLog("[BLE] 开始扫描...");
        scanner.startScan(scanCallback);
    }

    public void stopScan() {
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception ignored) {
            }
        }
        scanning = false;
    }

    public void connect(BluetoothDevice device) {
        stopScan();
        disconnect();
        listener.onLog("[BLE] 正在连接: " + device.getName() + " (" + device.getAddress() + ")"
                + " type=" + deviceTypeText(device.getType())
                + " bond=" + bondStateText(device.getBondState()));
        logScanRecord(device.getAddress());
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
    }

    private void logScanRecord(String addr) {
        ScanRecord rec = scanRecords.get(addr);
        if (rec == null) return;
        SparseArray<byte[]> mfg = rec.getManufacturerSpecificData();
        if (mfg != null && mfg.size() > 0) {
            for (int i = 0; i < mfg.size(); i++) {
                int id = mfg.keyAt(i);
                byte[] val = mfg.valueAt(i);
                listener.onLog(String.format(Locale.US, "[BLE] 广播 MfgData(0x%04X): %s", id, HexUtil.bytesToHex(val)));
            }
        }
        List<ParcelUuid> uuids = rec.getServiceUuids();
        if (uuids != null && !uuids.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < uuids.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(shortUuid(uuids.get(i).getUuid()));
            }
            listener.onLog("[BLE] 广播 ServiceUUIDs: " + sb);
        }
        Map<ParcelUuid, byte[]> svcData = rec.getServiceData();
        if (svcData != null && !svcData.isEmpty()) {
            for (Map.Entry<ParcelUuid, byte[]> e : svcData.entrySet()) {
                listener.onLog("[BLE] 广播 ServiceData(" + shortUuid(e.getKey().getUuid()) + "): " + HexUtil.bytesToHex(e.getValue()));
            }
        }
        byte[] raw = rec.getBytes();
        if (raw != null && raw.length > 0) {
            int end = raw.length;
            while (end > 0 && raw[end - 1] == 0) end--;
            if (end > 0) {
                listener.onLog("[BLE] 广播 Raw(" + end + "B): " + HexUtil.bytesToHex(raw, end));
            }
        }
    }

    private static String deviceTypeText(int t) {
        switch (t) {
            case BluetoothDevice.DEVICE_TYPE_CLASSIC: return "CLASSIC";
            case BluetoothDevice.DEVICE_TYPE_LE: return "LE";
            case BluetoothDevice.DEVICE_TYPE_DUAL: return "DUAL";
            default: return "UNKNOWN";
        }
    }

    private static String bondStateText(int s) {
        switch (s) {
            case BluetoothDevice.BOND_BONDED: return "BONDED";
            case BluetoothDevice.BOND_BONDING: return "BONDING";
            default: return "NONE";
        }
    }

    public void disconnect() {
        connected = false;
        connectedDevice = null;
        selectedWriteChar = null;
        services = new ArrayList<>();
        notifyEnabledUuids.clear();
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (Exception ignored) {
            }
            gatt = null;
        }
        listener.onBleStateChanged(false, "未连接");
        listener.onBleServicesReady(services, null);
    }

    public boolean toggleNotify(BluetoothGattCharacteristic ch) {
        if (!connected || gatt == null || ch == null) return false;
        boolean enable = !notifyEnabledUuids.contains(ch.getUuid());
        return setNotify(ch, enable);
    }

    public boolean setNotify(BluetoothGattCharacteristic ch, boolean enable) {
        if (!connected || gatt == null || ch == null) return false;
        gatt.setCharacteristicNotification(ch, enable);
        BluetoothGattDescriptor cccd = ch.getDescriptor(UUID_CCCD);
        if (cccd == null) {
            listener.onLog("[BLE] 特征 " + shortUuid(ch.getUuid()) + " 无 CCCD 描述符");
            return false;
        }
        boolean isIndicate = (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                && (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
        byte[] val = enable
                ? (isIndicate ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
        boolean ok;
        if (Build.VERSION.SDK_INT >= 33) {
            ok = gatt.writeDescriptor(cccd, val) == 0;
        } else {
            cccd.setValue(val);
            ok = gatt.writeDescriptor(cccd);
        }
        if (ok) {
            if (enable) notifyEnabledUuids.add(ch.getUuid());
            else notifyEnabledUuids.remove(ch.getUuid());
            listener.onLog("[BLE] " + (enable ? "开启" : "关闭") + " Notify: " + shortUuid(ch.getUuid()));
            listener.onBleNotifyStateChanged();
        } else {
            listener.onLog("[BLE] 切换 Notify 失败: " + shortUuid(ch.getUuid()));
        }
        return ok;
    }

    public boolean readCharacteristic(BluetoothGattCharacteristic ch) {
        if (!connected || gatt == null || ch == null) return false;
        boolean ok = gatt.readCharacteristic(ch);
        if (!ok) listener.onLog("[BLE] 读取失败: " + shortUuid(ch.getUuid()));
        return ok;
    }

    public boolean send(byte[] data) {
        if (!connected || gatt == null || selectedWriteChar == null) {
            listener.onLog("[BLE] 发送失败: 未连接或未选择可写特征");
            return false;
        }
        int props = selectedWriteChar.getProperties();
        int writeType = (props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
        if (Build.VERSION.SDK_INT >= 33) {
            return gatt.writeCharacteristic(selectedWriteChar, data, writeType) == 0;
        } else {
            selectedWriteChar.setWriteType(writeType);
            selectedWriteChar.setValue(data);
            return gatt.writeCharacteristic(selectedWriteChar);
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (result != null && result.getDevice() != null) {
                if (result.getScanRecord() != null) {
                    scanRecords.put(result.getDevice().getAddress(), result.getScanRecord());
                }
                listener.onBleDeviceFound(result.getDevice(), result.getRssi());
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            listener.onLog("[BLE] 扫描失败, code=" + errorCode);
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true;
                connectedDevice = g.getDevice();
                String name = connectedDevice.getName();
                String label = (name != null && !name.isEmpty() ? name + " " : "") + connectedDevice.getAddress();
                listener.onBleStateChanged(true, "已连接: " + label);
                listener.onLog("[BLE] 已连接，请求 MTU 512...");
                g.requestMtu(512);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false;
                connectedDevice = null;
                selectedWriteChar = null;
                services = new ArrayList<>();
                notifyEnabledUuids.clear();
                listener.onBleStateChanged(false, "已断开 (status=" + status + ")");
                listener.onBleServicesReady(services, null);
                listener.onLog("[BLE] 已断开, status=" + status);
                try {
                    g.close();
                } catch (Exception ignored) {
                }
                if (gatt == g) gatt = null;
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            listener.onLog("[BLE] MTU=" + mtu + " (status=" + status + ")，发现服务...");
            g.discoverServices();
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onLog("[BLE] 发现服务失败: " + status);
                return;
            }
            services = new ArrayList<>(g.getServices());
            BluetoothGattCharacteristic defaultWrite = null;
            BluetoothGattCharacteristic firstWrite = null;
            BluetoothGattCharacteristic defaultNotify = null;
            for (BluetoothGattService svc : services) {
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    if (UUID_DEFAULT_WRITE.equals(ch.getUuid())) {
                        defaultWrite = ch;
                    }
                    if (firstWrite == null && isWritable(ch)) {
                        firstWrite = ch;
                    }
                    if (UUID_DEFAULT_NOTIFY.equals(ch.getUuid())) {
                        defaultNotify = ch;
                    }
                }
            }
            selectedWriteChar = defaultWrite != null ? defaultWrite : firstWrite;
            listener.onLog("[BLE] 发现 " + services.size() + " 个服务"
                    + (selectedWriteChar != null ? "，默认写特征=" + shortUuid(selectedWriteChar.getUuid()) : ""));
            for (BluetoothGattService svc : services) {
                StringBuilder sb = new StringBuilder();
                sb.append("[BLE]   Svc ").append(shortUuid(svc.getUuid())).append(" -> ");
                List<BluetoothGattCharacteristic> chs = svc.getCharacteristics();
                for (int i = 0; i < chs.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(shortUuid(chs.get(i).getUuid())).append("[").append(propsText(chs.get(i))).append("]");
                }
                listener.onLog(sb.toString());
            }
            listener.onBleServicesReady(services, selectedWriteChar);

            if (defaultNotify != null) {
                setNotify(defaultNotify, true);
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            UUID chUuid = descriptor.getCharacteristic() != null ? descriptor.getCharacteristic().getUuid() : null;
            listener.onLog("[BLE] Descriptor 写入完成 " + shortUuid(chUuid) + " (status=" + status + ")");
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS && ch.getValue() != null) {
                listener.onBleDataReceived(ch.getUuid(), ch.getValue());
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS && value != null) {
                listener.onBleDataReceived(ch.getUuid(), value);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic) {
            byte[] val = characteristic.getValue();
            if (val != null) {
                listener.onBleDataReceived(characteristic.getUuid(), val);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic, byte[] value) {
            if (value != null) {
                listener.onBleDataReceived(characteristic.getUuid(), value);
            }
        }
    };
}
