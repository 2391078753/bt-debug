# BT Debug — Android BLE / SPP 协议调试工具

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)
![Target SDK](https://img.shields.io/badge/Target%20SDK-34-4F46E5)
![Build](https://img.shields.io/badge/Build-Zero%20Dependency%20%2F%20No%20Gradle-blue)
![License](https://img.shields.io/badge/License-MIT-green)

**BT Debug**（`com.qc.blesppdebug`）是一款轻量级、零第三方依赖的原生 Android 蓝牙调试工具，同时支持 **BLE（低功耗蓝牙）** 与 **SPP（经典蓝牙 RFCOMM）** 通信、自定义 HEX 快捷指令、二进制协议帧解析以及日志导出。

项目不依赖 Gradle 或 AndroidX，直接通过 PowerShell 脚本调用 Android SDK 工具链编译打包，最终 APK 体积仅约 **50 KB**。

---

## 功能特性

### 1. BLE 调试
- **可视化扫描弹窗**：支持按设备名称或 MAC 地址实时过滤、按 RSSI 信号强度降序排列、信号强度分级彩色徽章（强 `≥ -65 dBm` / 中 `-82 ~ -66 dBm` / 弱 `< -82 dBm`）以及「含无名设备」过滤开关。
- **GATT 服务与特征管理**：连接后自动请求 `MTU = 512` 并发现所有 GATT 服务，同时在终端日志完整输出广播包（`Manufacturer Data`、`Service UUIDs`、`Service Data`、`Raw`）及所有 GATT 服务/特征详情；支持按服务折叠/展开查看特征及属性徽章（`R` / `W` / `W_NR` / `N` / `I`）。
- **读写与订阅**：支持对任意可读特征单次读取、对任意支持 Notify/Indicate 的特征一键开关通知、动态切换发送目标写特征。
- **默认通道自动匹配**：发现服务时优先匹配通用串口特征 `0xFFE1`（否则自动选用首个可写特征），并支持在 GATT 列表中随时切换任意写特征或开启 Notify/Indicate。

### 2. SPP（经典蓝牙）调试
- **经典蓝牙扫描弹窗**：点击「扫描」即可优先列出手机已配对的经典/双模蓝牙设备（带「已配对」标签），并同步扫描发现附近经典蓝牙设备；支持按名称/MAC 过滤、RSSI 信号徽章与「含无名设备」开关，选中设备后自动回填 MAC 并弹出 UUID 确认框一键连接。
- **直连 RFCOMM 通道**：输入经典蓝牙 MAC 地址与 UUID 即可直连；安全通道连接失败时自动回退尝试非安全通道（`createInsecureRfcommSocketToServiceRecord`）。
- **常用 SPP UUID 收藏与记忆**：支持在 SPP 页面及连接弹窗中将常用 UUID 命名保存为标签（默认预置 `测试-SPP`），点击一键填入、长按编辑或删除，并自动记忆上次使用的 UUID。
- **BLE → SPP 智能联动**：BLE 已连接时，SPP 页签自动展示当前 BLE 设备快捷连接条，并按「已配对经典 MAC → 广播包 `0xFF` 提取 MAC → BLE 广播地址」优先级推荐连接 MAC，点击即可确认 MAC、选用或输入 UUID 并发起 SPP 连接。
- **流式粘包/拆包重组**：接收线程自动依据示例帧头（`55 AA` / `AA 55`）与帧长度字段（偏移 `7~8`，小端序）重组完整协议帧；非协议数据原样透传不阻塞。

### 3. 自定义快捷指令
- BLE 与 SPP 页签**共享**同一套快捷指令列表，点击即填入输入框并按当前所在页签通道发送，长按可编辑或删除。
- 支持新增、编辑、单条删除、全部删除与一键恢复默认指令，配置通过 `SharedPreferences`（JSON）本地持久化。
- 编辑器内置 **「自动修正 长度+校验」** 功能，可自动重算帧长与末字节累加和校验。

### 4. 协议解析与深色终端日志
- **共享实时日志**：BLE 与 SPP 收发记录统一汇总至深色终端面板，按时间、发送、接收、协议摘要、错误信息分色高亮，支持长按选择复制。
- **自动协议解析**：自动校验帧长与累加和（Checksum），识别已知指令名称，并以每行 16 字节带偏移量的 HEX Dump 格式展示数据。
- **自由导出日志**：支持最多 200 万字符内存缓存，点击 **「保存…」** 通过系统文件选择器（SAF）将日志导出为 `log_yyyy-MM-dd-HH-mm-ss.txt` 到任意存储位置。
- **输入体验优化**：底部固定 HEX 发送栏；聚焦输入并弹出软键盘时自动收起上方配置卡片，确保日志终端与输入框同屏可见。

---

## 默认示例协议帧格式说明

工具内置了一套通用的二进制示例协议格式（用于演示 `ProtocolFormatter` 自动解析、`SppManager` 拆包重组与 `CommandStore.fixFrame` 自动校验），实际使用时可按需发送任意自定义 HEX 数据或修改源码适配自己的协议：

| 偏移 | 长度 | 字段 | 说明 |
| :--- | :--- | :--- | :--- |
| `0 ~ 1` | 2 B | `header` | 示例帧头：`55 AA`（请求：APP → 设备）或 `AA 55`（响应：设备 → APP） |
| `2` | 1 B | `flags` | 标志字节 |
| `3` | 1 B | `seq` | 包序号 |
| `4` | 1 B | `reserved` | 保留字节 |
| `5 ~ 6` | 2 B | `cmdID` | 命令字（**大端序**） |
| `7 ~ 8` | 2 B | `length` | 整帧总长度（**小端序**，至少 10 字节） |
| `9 ~ N-2` | N-10 B | `data` | 有效载荷（Payload） |
| `N-1` | 1 B | `checksum` | 校验和（前面所有字节累加和的低 8 位） |

### 内置示例命令字

| Command ID | 名称 | 说明 |
| :--- | :--- | :--- |
| `0x0001` | `PING` | 心跳测试 |
| `0x0002` | `GET_INFO` | 查询设备信息 |
| `0x0003` | `GET_STATUS` | 查询设备状态 |
| `0x0004` | `ECHO_TEST` | 回环测试 |

### 默认预置快捷指令

| 名称 | HEX 帧 |
| :--- | :--- |
| 心跳 Ping | `55 AA 00 00 00 00 01 0A 00 0A` |
| 设备信息 | `55 AA 00 00 00 00 02 0A 00 0B` |
| 查询状态 | `55 AA 00 00 00 00 03 0A 00 0C` |
| 回环测试 | `55 AA 00 00 00 00 04 0C 00 11 22 42` |

---

## 项目结构

```text
ble_spp_apk/
├── .github/workflows/
│   └── build.yml                                 # GitHub Actions 自动编译 APK 工作流
├── app/
│   └── src/main/
│       ├── AndroidManifest.xml                   # 应用清单与蓝牙权限声明（minSdk 26 / targetSdk 34）
│       ├── res/drawable/ic_launcher.xml          # 矢量应用图标
│       └── java/com/qc/blesppdebug/
│           ├── MainActivity.java                 # 主界面（BLE/SPP 双页签、GATT 面板、快捷指令、终端日志）
│           ├── BleManager.java                   # BLE 扫描、GATT 连接、MTU 协商、特征读写与 Notify 管理
│           ├── BleScanDialog.java                # BLE 设备扫描与过滤弹窗
│           ├── SppManager.java                   # 经典蓝牙扫描、RFCOMM 连接与流式协议帧重组
│           ├── SppScanDialog.java                # 经典蓝牙（SPP）扫描与已配对设备选择弹窗
│           ├── ProtocolFormatter.java            # 二进制协议帧摘要解析与 16B HEX Dump 格式化
│           ├── CommandStore.java                 # 快捷指令 JSON 持久化与帧长/校验和自动修正
│           ├── UuidStore.java                    # 常用 SPP UUID 收藏列表与上次使用 UUID 持久化
│           ├── LogStore.java                     # BLE/SPP 共享内存日志缓存与文件导出
│           ├── FlowLayout.java                   # 快捷指令标签流式换行布局
│           └── HexUtil.java                      # HEX 字符串与字节数组互转工具
├── build_apk.ps1                                 # 无 Gradle 一键编译、打包、对齐与签名脚本
├── .gitignore                                    # Git 忽略规则（忽略 build/、*.apk、*.keystore 等）
├── CHANGELOG.md                                  # 版本更新日志
├── LICENSE                                       # MIT 开源许可证
└── README.md                                     # 项目说明文档
```

---

## 构建与安装

### 环境要求
- **操作系统**：Windows（PowerShell）
- **JDK**：JDK 11 及以上（需确保 `javac`、`jar`、`keytool` 在 `PATH` 中）
- **Android SDK**：优先读取 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT` 环境变量，未设置时默认回退至 `%LOCALAPPDATA%\Android\Sdk`，需安装：
  - `platforms/android-34`
  - `build-tools/34.0.0`（包含 `aapt2`、`d8`、`zipalign`、`apksigner`）

### 一键编译 APK

在项目根目录执行：

```powershell
.\build_apk.ps1
```

脚本将依次执行资源编译链接（`aapt2`）、Java 编译（`javac`）、DEX 转换（`d8`）、打包对齐（`zipalign`）与签名（`apksigner`），最终在根目录生成 `ble_spp_debug.apk`。若本地不存在 `debug.keystore`，脚本会自动生成调试签名密钥。

### GitHub Actions 自动构建

推送到 `main` 分支或手动触发 `.github/workflows/build.yml` 时，GitHub Actions 会自动编译并在构建 Artifacts 中产出 `ble_spp_debug.apk`。

### 安装到设备

```powershell
adb install -r .\ble_spp_debug.apk
```

---

## 系统与权限要求

- **最低系统版本**：Android 8.0（API 26）
- **目标系统版本**：Android 14（API 34）
- **所需权限**：
  - **Android 12+**：`BLUETOOTH_SCAN`（已声明 `neverForLocation`）、`BLUETOOTH_CONNECT`
  - **Android 8.0 ~ 11**：`BLUETOOTH`、`BLUETOOTH_ADMIN`、`ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`（BLE 扫描所需）

---

## 许可证

本项目基于 [MIT License](LICENSE) 开源。
