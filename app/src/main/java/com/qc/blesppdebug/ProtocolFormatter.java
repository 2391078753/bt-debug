package com.qc.blesppdebug;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 通用示例二进制协议解析与日志格式化
 * 示例帧格式: header(2B: 55 AA / AA 55) flags(1B) seq(1B) reserved(1B) cmdID(2B 大端) length(2B 小端) data(N) checksum(1B)
 */
public class ProtocolFormatter {
    private static final Map<Integer, String> CMD_NAMES = new HashMap<>();

    static {
        CMD_NAMES.put(0x0001, "PING");
        CMD_NAMES.put(0x0002, "GET_INFO");
        CMD_NAMES.put(0x0003, "GET_STATUS");
        CMD_NAMES.put(0x0004, "ECHO_TEST");
    }

    /** 帧头是否为通用示例协议头 (请求 55 AA / 响应 AA 55) */
    public static boolean isKnownHeader(byte b0, byte b1) {
        int h0 = b0 & 0xFF, h1 = b1 & 0xFF;
        return (h0 == 0x55 && h1 == 0xAA) || (h0 == 0xAA && h1 == 0x55);
    }

    /** 生成一行协议摘要，无法解析时返回 null */
    public static String summary(byte[] d) {
        if (d == null || d.length < 10 || !isKnownHeader(d[0], d[1])) {
            return null;
        }
        int cmd = ((d[5] & 0xFF) << 8) | (d[6] & 0xFF);
        int len = (d[7] & 0xFF) | ((d[8] & 0xFF) << 8);
        String name = CMD_NAMES.get(cmd);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "CMD=0x%04X", cmd));
        if (name != null) sb.append('(').append(name).append(')');
        sb.append(String.format(Locale.US, " LEN=%d", len));
        if (len != d.length) {
            sb.append(String.format(Locale.US, " [长度不符,实收%dB]", d.length));
        } else {
            int sum = 0;
            for (int i = 0; i < len - 1; i++) sum += d[i] & 0xFF;
            boolean ok = (sum & 0xFF) == (d[len - 1] & 0xFF);
            sb.append(ok ? " SUM=OK" : String.format(Locale.US, " SUM=ERR(应为%02X)", sum & 0xFF));
            int payloadLen = len - 10;
            if (payloadLen > 0) {
                sb.append(String.format(Locale.US, " PAYLOAD=%dB", payloadLen));
            }
        }
        return sb.toString();
    }

    /** HEX 按每行 16 字节输出，带偏移，便于阅读长包 */
    public static String hexDump(byte[] d, String indent) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d.length; i += 16) {
            if (i > 0) sb.append('\n');
            sb.append(indent).append(String.format(Locale.US, "%04X: ", i));
            int end = Math.min(i + 16, d.length);
            for (int j = i; j < end; j++) {
                sb.append(String.format(Locale.US, "%02X", d[j] & 0xFF));
                if (j < end - 1) sb.append(' ');
            }
        }
        return sb.toString();
    }
}
