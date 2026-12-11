# 更新日志 (Changelog)

本项目遵循语义化版本规范。

## [1.8] - 2026-12-11

### 新增与优化
- **常用 SPP UUID 收藏与记忆**：新增 `UuidStore`，支持在 SPP 页面和「连接 SPP」弹窗中保存、点击选用、长按编辑/删除常用 UUID（默认预置 `测试-SPP`），并自动持久化上次使用的 UUID。
- **BLE 广播包与 GATT 日志输出**：连接 BLE 时自动在终端日志打印 `Manufacturer Data`、`Service UUIDs`、`Service Data`、原始广播包及完整 GATT 服务/特征列表。
- **BLE → SPP 智能 MAC 推荐**：按「已配对经典 MAC → 广播包 `0xFF` 提取 MAC → BLE 广播地址」优先级自动推荐 SPP 连接 MAC，并在弹窗中提供一键切换 BLE 地址与扫描经典设备入口。
- **界面排版优化**：BLE 连接卡片改为独立一行完整展示设备名与 BLE 地址，避免被右侧按钮遮挡；精简连接 SPP 弹窗文案。
- **SPP 经典蓝牙扫描弹窗**：SPP 页签新增「扫描」按钮，优先列出已配对经典/双模蓝牙设备并实时扫描附近设备，支持名称/MAC 过滤、RSSI 徽章及点击后确认 UUID 连接。
- **BLE 调试功能**：支持 BLE 设备扫描与 RSSI 排序、MTU 512 协商、GATT 服务/特征折叠展示、特征读写与 Notify/Indicate 切换。
- **SPP 直连与 BLE 联动**：支持安全/非安全 RFCOMM 自动回退、标准 SPP UUID 一键填入、BLE 快捷直连 SPP 与流式协议帧重组。
- **自定义快捷指令**：BLE/SPP 共享快捷指令，支持本地持久化与帧长/校验和自动修正。
- **深色终端日志**：BLE/SPP 共享彩色日志、协议摘要解析、16B HEX Dump 与 SAF 另存为文本文件。
- **无 Gradle 轻量构建**：通过 `build_apk.ps1` 直接调用 Android SDK 工具链打包，并支持 GitHub Actions 自动构建。
