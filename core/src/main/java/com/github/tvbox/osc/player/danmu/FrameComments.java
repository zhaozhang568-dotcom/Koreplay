package com.github.tvbox.osc.player.danmu;

import android.text.TextUtils;

import com.github.tvbox.osc.bean.Danmu;
import com.github.tvbox.osc.util.DanmuHelper;

import java.util.Arrays;
import java.util.List;

/**
 * 一集弹幕的只读数据，按出现时间排好序，按列存（每个字段一个数组），
 * 取窗口靠二分查找，播放中不再分配对象。
 */
final class FrameComments {
    static final int TYPE_SCROLL = 1;
    static final int TYPE_BOTTOM = 4;
    static final int TYPE_TOP = 5;
    static final int TYPE_REVERSE = 6;
    static final int TYPE_SPECIAL = 7;

    final int size;
    final long[] time;
    final byte[] type;
    final int[] color;
    final float[] fontSize;
    final String[] text;
    /** 原始序号：配色和特效按它取稳定的种子 */
    final int[] index;
    final FrameSpecial[] special;
    /** 高级弹幕按出现时间索引，并以累计最晚结束时间跳过已过期区间。 */
    int[] specialIndices = new int[0];
    private long[] specialMaxEnd = new long[0];
    int maxScrollTextLength;
    float maxScrollFontSize = 25f;

    private FrameComments(int size) {
        this.size = size;
        time = new long[size];
        type = new byte[size];
        color = new int[size];
        fontSize = new float[size];
        text = new String[size];
        index = new int[size];
        special = new FrameSpecial[size];
    }

    /** 第一条时间不小于 ms 的下标 */
    int lowerBound(double ms) {
        int lo = 0;
        int hi = size;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (time[mid] < ms) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** 第一条时间大于 ms 的下标 */
    int upperBound(double ms) {
        int lo = 0;
        int hi = size;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (time[mid] <= ms) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    int firstUnexpiredSpecial(double ms) {
        int lo = 0, hi = specialMaxEnd.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (specialMaxEnd[mid] <= ms) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** 后台线程调用：把 XML 解出的原始条目转成按时间排序的列存数据 */
    static FrameComments build(List<Danmu.Data> data, Parser.CancelChecker cancel) {
        int n = data == null ? 0 : data.size();
        long[] rawTime = new long[n];
        byte[] rawType = new byte[n];
        int[] rawColor = new int[n];
        float[] rawSize = new float[n];
        String[] rawText = new String[n];
        FrameSpecial[] rawSpecial = new FrameSpecial[n];
        long[] keys = new long[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if ((i & 1023) == 0 && cancel != null && cancel.isCancelled()) return empty();
            Danmu.Data item = data.get(i);
            try {
                String[] values = item.getParam().split(",", 5);
                if (values.length < 4) continue;
                int mode = Parser.parseType(values[1]);
                // 2、3 也是 B 站的滚动弹幕
                if (mode == 2 || mode == 3) mode = TYPE_SCROLL;
                if (mode == TYPE_BOTTOM && !DanmuHelper.isShowBottom()) continue;
                if (mode == TYPE_TOP && !DanmuHelper.isShowTop()) continue;
                if (mode == TYPE_SCROLL && !DanmuHelper.isShowScroll()) continue;
                if (mode == TYPE_REVERSE && !DanmuHelper.isShowReverse()) continue;
                if (mode != TYPE_SCROLL && mode != TYPE_BOTTOM && mode != TYPE_TOP
                        && mode != TYPE_REVERSE && mode != TYPE_SPECIAL) {
                    mode = TYPE_SCROLL;
                }
                double seconds = Double.parseDouble(values[0]);
                if (Double.isNaN(seconds) || Double.isInfinite(seconds)) continue;
                long ms = (long) (seconds * 1000d);
                if (ms < 0) ms = 0;
                if (ms > (Long.MAX_VALUE >>> 22)) continue;
                String sizeValue = values[2].trim();
                String colorValue = values[3].trim();
                // 部分源是 p=时间,模式,颜色,用户... ；B 站是 p=时间,模式,字号,颜色,...
                if (Parser.looksLikeColor(sizeValue) || Parser.looksLikeUserId(colorValue)) {
                    colorValue = sizeValue;
                    sizeValue = "25";
                }
                float parsedSize = Float.parseFloat(sizeValue);
                if (Float.isNaN(parsedSize) || Float.isInfinite(parsedSize) || parsedSize <= 0f) parsedSize = 25f;
                String content = Parser.decodeXmlString(item.getText());
                FrameSpecial special = null;
                if (mode == TYPE_SPECIAL) {
                    if (!content.startsWith("[") || !content.endsWith("]")) continue;
                    special = FrameSpecial.parse(content);
                    if (special == null) continue;
                    content = special.text;
                }
                if (TextUtils.isEmpty(content) || content.trim().isEmpty()) continue;
                rawTime[count] = ms;
                rawType[count] = (byte) mode;
                rawColor[count] = Parser.parseColor(colorValue);
                rawSize[count] = Math.min(parsedSize, 96f);
                rawText[count] = content;
                rawSpecial[count] = special;
                // 时间相同的保持原顺序：高位放时间，低 21 位放序号
                keys[count] = (ms << 21) | (count & 0x1FFFFF);
                count++;
            } catch (Throwable ignored) {
            }
        }
        if (count > 0x1FFFFF) count = 0x1FFFFF;
        long[] sorted = Arrays.copyOf(keys, count);
        Arrays.sort(sorted);
        FrameComments out = new FrameComments(count);
        int specialCount = 0;
        for (int k = 0; k < count; k++) {
            int src = (int) (sorted[k] & 0x1FFFFF);
            out.time[k] = rawTime[src];
            out.type[k] = rawType[src];
            out.color[k] = rawColor[src];
            out.fontSize[k] = rawSize[src];
            out.text[k] = rawText[src];
            out.special[k] = rawSpecial[src];
            out.index[k] = src;
            if (out.special[k] != null) specialCount++;
            if (out.type[k] == TYPE_SCROLL || out.type[k] == TYPE_REVERSE) {
                out.maxScrollTextLength = Math.max(out.maxScrollTextLength, out.text[k].length());
                out.maxScrollFontSize = Math.max(out.maxScrollFontSize, out.fontSize[k]);
            }
        }
        out.specialIndices = new int[specialCount];
        out.specialMaxEnd = new long[specialCount];
        int j = 0;
        long end = 0L;
        for (int k = 0; k < count; k++) {
            if (out.special[k] == null) continue;
            out.specialIndices[j] = k;
            long duration = out.special[k].durationMs;
            long itemEnd = duration > Long.MAX_VALUE - out.time[k] ? Long.MAX_VALUE : out.time[k] + duration;
            out.specialMaxEnd[j++] = end = Math.max(end, itemEnd);
        }
        return out;
    }

    static FrameComments empty() {
        return new FrameComments(0);
    }
}
