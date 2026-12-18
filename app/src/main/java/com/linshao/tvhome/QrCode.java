package com.linshao.tvhome;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/**
 * 极简 QR 码编码器（零第三方依赖）：Byte 模式、纠错等级 M、版本 1–6、
 * 固定掩码 0。掩码只影响观感优化，不影响扫码识别，固定掩码可省掉
 * 惩罚评分；格式信息按标准 BCH 编码，扫码器照常识别。
 * 容量足够装下局域网遥控地址（http://192.168.x.x:9527 约 24 字节）。
 * 纯 Java 无 Android 依赖，返回模块矩阵（true=黑），由调用方绘图。
 */
final class QrCode {

    // 版本 1–6、纠错等级 M 的参数表
    private static final int[] TOTAL_CODEWORDS = {26, 44, 70, 100, 134, 172};
    private static final int[] ECC_PER_BLOCK = {10, 16, 26, 18, 24, 16};
    private static final int[] NUM_BLOCKS = {1, 1, 1, 2, 2, 4};
    private static final int[] REMAINDER_BITS = {0, 7, 7, 7, 7, 7};
    private static final int[][] ALIGNMENT_CENTERS = {
            {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}
    };

    private QrCode() {
    }

    /** 编码文本为 QR 模块矩阵；太长装不下返回 null。 */
    static boolean[][] encode(String text) {
        byte[] data;
        try {
            data = text.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            return null;
        }
        int version = -1;
        int dataCw = 0;
        for (int v = 1; v <= 6; v++) {
            int dc = TOTAL_CODEWORDS[v - 1]
                    - ECC_PER_BLOCK[v - 1] * NUM_BLOCKS[v - 1];
            if (4 + 8 + data.length * 8 <= dc * 8) {
                version = v;
                dataCw = dc;
                break;
            }
        }
        if (version < 0) return null;

        // ---- 数据码字：模式 0100 + 8 位长度 + 数据 + 终止符 + 填充
        List<Boolean> bits = new ArrayList<Boolean>();
        appendBits(bits, 0x4, 4);
        appendBits(bits, data.length, 8);
        for (byte b : data) appendBits(bits, b & 0xFF, 8);
        int capacity = dataCw * 8;
        appendBits(bits, 0, Math.min(4, capacity - bits.size()));
        appendBits(bits, 0, (8 - bits.size() % 8) % 8);
        for (int pad = 0xEC; bits.size() < capacity; pad ^= 0xEC ^ 0x11) {
            appendBits(bits, pad, 8);
        }
        byte[] dataBytes = new byte[dataCw];
        for (int i = 0; i < bits.size(); i++) {
            if (bits.get(i)) dataBytes[i >>> 3] |= (byte) (1 << (7 - (i & 7)));
        }

        // ---- 分块 + Reed-Solomon 纠错 + 交织
        int numBlocks = NUM_BLOCKS[version - 1];
        int eccLen = ECC_PER_BLOCK[version - 1];
        int shortBlockLen = dataCw / numBlocks;
        int longBlocks = dataCw % numBlocks;
        byte[][] blocks = new byte[numBlocks][];
        byte[][] eccs = new byte[numBlocks][];
        byte[] divisor = rsDivisor(eccLen);
        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int len = shortBlockLen + (i >= numBlocks - longBlocks ? 1 : 0);
            blocks[i] = new byte[len];
            System.arraycopy(dataBytes, offset, blocks[i], 0, len);
            offset += len;
            eccs[i] = rsRemainder(blocks[i], divisor);
        }
        byte[] result = new byte[TOTAL_CODEWORDS[version - 1]];
        int pos = 0;
        int maxLen = shortBlockLen + (longBlocks > 0 ? 1 : 0);
        for (int i = 0; i < maxLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                if (i < blocks[b].length) result[pos++] = blocks[b][i];
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                result[pos++] = eccs[b][i];
            }
        }

        // ---- 绘模块矩阵
        int size = version * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] function = new boolean[size][size];
        drawFunctionPatterns(modules, function, version);
        drawFormatBits(modules, function, 0); // 先占位标记功能模块
        drawCodewords(modules, function, result,
                REMAINDER_BITS[version - 1]);
        drawFormatBits(modules, function, 0); // 掩码 0 的正式格式信息
        return modules;
    }

    private static void appendBits(List<Boolean> bits, int value, int len) {
        for (int i = len - 1; i >= 0; i--) {
            bits.add(((value >>> i) & 1) != 0);
        }
    }

    // ---------------------------------------------------------- Reed-Solomon

    private static byte[] rsDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) reedSolomonMultiply(result[j] & 0xFF, root);
                if (j + 1 < result.length) result[j] ^= result[j + 1];
            }
            root = reedSolomonMultiply(root, 0x02);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) {
                result[i] ^= (byte) reedSolomonMultiply(
                        divisor[i] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int reedSolomonMultiply(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            if (((y >>> i) & 1) != 0) z ^= x;
        }
        return z;
    }

    // ---------------------------------------------------------- 模块绘制

    private static void setFunction(boolean[][] modules, boolean[][] function,
                                    int x, int y, boolean dark) {
        if (0 <= x && x < modules.length && 0 <= y && y < modules.length) {
            modules[y][x] = dark;
            function[y][x] = true;
        }
    }

    private static void drawFunctionPatterns(boolean[][] modules,
                                             boolean[][] function, int version) {
        int size = modules.length;
        // 时序图案
        for (int i = 0; i < size; i++) {
            setFunction(modules, function, 6, i, i % 2 == 0);
            setFunction(modules, function, i, 6, i % 2 == 0);
        }
        // 三个定位图案
        drawFinder(modules, function, 3, 3);
        drawFinder(modules, function, size - 4, 3);
        drawFinder(modules, function, 3, size - 4);
        // 对齐图案
        int[] centers = ALIGNMENT_CENTERS[version - 1];
        for (int cy : centers) {
            for (int cx : centers) {
                // 跳过与定位图案重叠的三个角
                boolean corner = (cx == centers[0] && cy == centers[0])
                        || (cx == centers[0] && cy == centers[centers.length - 1])
                        || (cx == centers[centers.length - 1] && cy == centers[0]);
                if (!corner) drawAlignment(modules, function, cx, cy);
            }
        }
    }

    private static void drawFinder(boolean[][] modules, boolean[][] function,
                                   int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunction(modules, function, cx + dx, cy + dy,
                        dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlignment(boolean[][] modules, boolean[][] function,
                                      int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                setFunction(modules, function, cx + dx, cy + dy,
                        Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private static void drawFormatBits(boolean[][] modules,
                                       boolean[][] function, int mask) {
        int size = modules.length;
        // 纠错等级 M 的指示位为 00；data = 00 + 掩码 3 位
        int data = mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;
        // 第一份（左上）
        for (int i = 0; i <= 5; i++) {
            setFunction(modules, function, 8, i, getBit(bits, i));
        }
        setFunction(modules, function, 8, 7, getBit(bits, 6));
        setFunction(modules, function, 8, 8, getBit(bits, 7));
        setFunction(modules, function, 7, 8, getBit(bits, 8));
        for (int i = 9; i < 15; i++) {
            setFunction(modules, function, 14 - i, 8, getBit(bits, i));
        }
        // 第二份（右上 + 左下）与深色模块
        for (int i = 0; i < 8; i++) {
            setFunction(modules, function, size - 1 - i, 8, getBit(bits, i));
        }
        for (int i = 8; i < 15; i++) {
            setFunction(modules, function, 8, size - 15 + i, getBit(bits, i));
        }
        setFunction(modules, function, 8, size - 8, true);
    }

    private static boolean getBit(int value, int index) {
        return ((value >>> index) & 1) != 0;
    }

    private static void drawCodewords(boolean[][] modules,
                                      boolean[][] function,
                                      byte[] data, int remainderBits) {
        int size = modules.length;
        int totalBits = data.length * 8 + remainderBits;
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // 跳过垂直时序列
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 0x2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!function[y][x]) {
                        boolean bit = i < data.length * 8
                                && getBit(data[i >>> 3] & 0xFF, 7 - (i & 7));
                        if ((x + y) % 2 == 0) bit = !bit; // 掩码 0
                        modules[y][x] = bit;
                        i++;
                    }
                }
            }
        }
        // i 应等于 totalBits（数据位 + 余数位），此处不抛错以免桌面崩溃
    }
}
