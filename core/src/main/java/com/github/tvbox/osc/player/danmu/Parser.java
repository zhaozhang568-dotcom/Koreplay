package com.github.tvbox.osc.player.danmu;

import android.graphics.Color;
import android.text.TextUtils;

import com.github.tvbox.osc.bean.Danmu;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.SSL.SSLSocketFactoryCompat;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

import master.flame.danmaku.danmaku.model.AlphaValue;
import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.Duration;
import master.flame.danmaku.danmaku.model.IDanmakus;
import master.flame.danmaku.danmaku.model.IDisplayer;
import master.flame.danmaku.danmaku.model.SpecialDanmaku;
import master.flame.danmaku.danmaku.model.android.DanmakuFactory;
import master.flame.danmaku.danmaku.model.android.Danmakus;
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser;
import master.flame.danmaku.danmaku.util.DanmakuUtils;
import okhttp3.OkHttpClient;
import okhttp3.Request;

public class Parser extends BaseDanmakuParser {
    public interface CancelChecker {
        boolean isCancelled();
    }

    private static final long HTTP_TIMEOUT_MS = 20 * 1000L;
    private static final int INITIAL_BATCH_SIZE = 500;
    private static final int APPEND_BATCH_SIZE = 1000;
    private static final X509TrustManager TRUST_ALL_CERT = new X509TrustManager() {
        @Override
        public void checkClientTrusted(java.security.cert.X509Certificate[] chain, String authType) throws CertificateException {
        }

        @Override
        public void checkServerTrusted(java.security.cert.X509Certificate[] chain, String authType) throws CertificateException {
        }

        @Override
        public java.security.cert.X509Certificate[] getAcceptedIssuers() {
            return new java.security.cert.X509Certificate[]{};
        }
    };
    private static final HostnameVerifier TRUST_ALL_HOSTNAME = new HostnameVerifier() {
        @Override
        public boolean verify(String hostname, SSLSession session) {
            return true;
        }
    };
    private static volatile OkHttpClient HTTP_CLIENT = buildHttpClient(false);
    private static volatile OkHttpClient UNSAFE_HTTP_CLIENT = buildHttpClient(true);
    private final Danmu danmu;
    private final CancelChecker cancelChecker;
    private final long initialPosition;
    private float scaleX;
    private float scaleY;
    private int index;
    private int beforeCursor;
    private int afterCursor;
    private boolean initialComplete;
    private boolean initialBatchDone;
    private int invalidCount;

    public Parser(String input) {
        this(input, null);
    }

    public Parser(String input, CancelChecker cancelChecker) {
        this(input, cancelChecker, 0);
    }

    public Parser(String input, CancelChecker cancelChecker, long initialPosition) {
        this.cancelChecker = cancelChecker;
        this.initialPosition = Math.max(0, initialPosition);
        this.danmu = Danmu.fromXml(loadSource(input, cancelChecker), this.initialPosition,
                cancelChecker == null ? null : cancelChecker::isCancelled);
    }

    public int getDanmuCount() {
        return danmu.getData().size();
    }

    /** 取弹幕原文：file 读本地、http 拉网络（超时/证书失败各重试一次），其余当作 XML 本体 */
    static String loadSource(String input, CancelChecker checker) {
        if (isCancelled(checker)) return "";
        if (TextUtils.isEmpty(input)) return "";
        String source = input.trim();
        if (source.startsWith("file")) return FileUtils.read(source);
        if (source.startsWith("http")) {
            try {
                if (isCancelled(checker)) return "";
                okhttp3.Response response = executeHttp(source);
                if (isCancelled(checker)) {
                    response.close();
                    return "";
                }
                String content = readBody(response);
                LOG.i("echo-danmu http code: " + response.code()
                        + ", encoding: " + response.header("Content-Encoding", "")
                        + ", length: " + content.length());
                return content;
            } catch (SocketTimeoutException e) {
                if (isLocalProxy(source)) {
                    try {
                        LOG.e("echo-danmu load timeout, retry local proxy");
                        if (isCancelled(checker)) return "";
                        okhttp3.Response response = executeHttp(source);
                        if (isCancelled(checker)) {
                            response.close();
                            return "";
                        }
                        String content = readBody(response);
                        LOG.i("echo-danmu retry http code: " + response.code()
                                + ", encoding: " + response.header("Content-Encoding", "")
                                + ", length: " + content.length());
                        return content;
                    } catch (Throwable retryError) {
                        LOG.e("echo-danmu retry error: " + retryError.getMessage());
                    }
                }
                LOG.e("echo-danmu load error: timeout");
                return "";
            } catch (Throwable th) {
                if (source.startsWith("https") && isSslError(th)) {
                    try {
                        LOG.i("echo-danmu ssl verify failed, retry unsafe ssl");
                        if (isCancelled(checker)) return "";
                        okhttp3.Response response = executeUnsafeHttp(source);
                        if (isCancelled(checker)) {
                            response.close();
                            return "";
                        }
                        String content = readBody(response);
                        LOG.i("echo-danmu unsafe ssl http code: " + response.code()
                                + ", encoding: " + response.header("Content-Encoding", "")
                                + ", length: " + content.length());
                        return content;
                    } catch (Throwable retryError) {
                        LOG.e("echo-danmu unsafe ssl retry error: " + retryError.getMessage());
                    }
                }
                LOG.e("echo-danmu load error: " + th.getMessage());
                return "";
            }
        }
        return source;
    }

    private boolean isCancelled() {
        return cancelChecker != null && cancelChecker.isCancelled();
    }

    private static boolean isCancelled(CancelChecker checker) {
        return checker != null && checker.isCancelled();
    }

    private static OkHttpClient buildHttpClient(boolean unsafeSsl) {
        OkHttpClient base = OkGoHelper.getDefaultClient();
        OkHttpClient.Builder builder = base != null ? base.newBuilder() : new OkHttpClient.Builder().proxySelector(OkGoHelper.proxySelector()).proxyAuthenticator(OkGoHelper.proxyAuthenticator());
        builder.readTimeout(HTTP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        builder.writeTimeout(HTTP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        builder.connectTimeout(HTTP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        builder.retryOnConnectionFailure(true);
        if (unsafeSsl) {
            SSLSocketFactory sslSocketFactory = new SSLSocketFactoryCompat(TRUST_ALL_CERT);
            builder.sslSocketFactory(sslSocketFactory, TRUST_ALL_CERT);
            builder.hostnameVerifier(TRUST_ALL_HOSTNAME);
        }
        return builder.build();
    }

    public static synchronized void resetHttpClient() {
        HTTP_CLIENT = buildHttpClient(false);
        UNSAFE_HTTP_CLIENT = buildHttpClient(true);
    }

    private static okhttp3.Response executeHttp(String source) throws IOException {
        Request request = new Request.Builder().url(source).get().build();
        return HTTP_CLIENT.newCall(request).execute();
    }

    private static okhttp3.Response executeUnsafeHttp(String source) throws IOException {
        Request request = new Request.Builder().url(source).get().build();
        return UNSAFE_HTTP_CLIENT.newCall(request).execute();
    }

    private static boolean isSslError(Throwable th) {
        while (th != null) {
            if (th instanceof SSLException) return true;
            th = th.getCause();
        }
        return false;
    }

    private static boolean isLocalProxy(String source) {
        return source.startsWith("http://127.0.0.1:")
                || source.startsWith("http://localhost:");
    }

    private static String readBody(okhttp3.Response response) throws IOException {
        if (response.body() == null) return "";
        byte[] bytes = response.body().bytes();
        if (looksXml(bytes)) return new String(bytes, "UTF-8");
        String encoding = response.header("Content-Encoding", "");
        if ("gzip".equalsIgnoreCase(encoding)) {
            bytes = readAll(new GZIPInputStream(new ByteArrayInputStream(bytes)));
        } else if ("deflate".equalsIgnoreCase(encoding)) {
            bytes = inflate(bytes);
        }
        return new String(bytes, "UTF-8");
    }

    private static boolean looksXml(byte[] bytes) {
        if (bytes == null) return false;
        for (byte value : bytes) {
            char ch = (char) (value & 0xff);
            if (Character.isWhitespace(ch)) continue;
            return ch == '<';
        }
        return false;
    }

    private static byte[] inflate(byte[] bytes) throws IOException {
        try {
            return readAll(new InflaterInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException e) {
            Inflater inflater = new Inflater(true);
            try {
                return readAll(new InflaterInputStream(new ByteArrayInputStream(bytes), inflater));
            } finally {
                inflater.end();
            }
        }
    }

    private static byte[] readAll(InputStream input) throws IOException {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } finally {
            input.close();
        }
    }

    @Override
    protected Danmakus parse() {
        List<Danmu.Data> data = danmu.getData();
        int start = 0;
        int end = Math.min(data.size(), start + INITIAL_BATCH_SIZE);
        beforeCursor = start;
        afterCursor = end;
        List<BaseDanmaku> items = createDanmakus(data, start, end);
        initialComplete = !isCancelled();
        initialBatchDone = true;
        LOG.i("echo-danmu rendered initial count: " + items.size() + ", pending: " + (data.size() - (end - start))
                + ", invalid: " + invalidCount);
        Danmakus result = new Danmakus(IDanmakus.ST_BY_TIME);
        for (BaseDanmaku item : items) result.addItem(item);
        return result;
    }

    public synchronized boolean hasMoreDanmaku() {
        return !initialComplete || beforeCursor > 0 || afterCursor < danmu.getData().size();
    }

    public synchronized List<BaseDanmaku> parseNextBatch() {
        // 首批还没画出去就补批会重复添加同一批弹幕
        if (!initialBatchDone) return Collections.emptyList();
        List<Danmu.Data> data = danmu.getData();
        int from;
        int to;
        if (afterCursor < data.size()) {
            from = afterCursor;
            to = Math.min(data.size(), from + APPEND_BATCH_SIZE);
            afterCursor = to;
        } else if (beforeCursor > 0) {
            to = beforeCursor;
            from = Math.max(0, to - APPEND_BATCH_SIZE);
            beforeCursor = from;
        } else {
            return Collections.emptyList();
        }
        return createDanmakus(data, from, to);
    }

    private List<BaseDanmaku> createDanmakus(List<Danmu.Data> data, int from, int to) {
        List<BaseDanmaku> items = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            if (isCancelled()) break;
            BaseDanmaku danmaku = createDanmaku(data.get(i));
            if (danmaku != null) {
                items.add(danmaku);
            } else {
                invalidCount++;
            }
        }
        return items;
    }

    @Override
    public BaseDanmakuParser setDisplayer(IDisplayer display) {
        super.setDisplayer(display);
        scaleX = mDispWidth / DanmakuFactory.BILI_PLAYER_WIDTH;
        scaleY = mDispHeight / DanmakuFactory.BILI_PLAYER_HEIGHT;
        return this;
    }

    private BaseDanmaku createDanmaku(Danmu.Data data) {
        try {
            String[] values = data.getParam().split(",", 5);
            if (values.length < 4) return null;
            int type = parseType(values[1]);
            // 2、3 也是 B 站的滚动弹幕
            if (type == 2 || type == 3) type = BaseDanmaku.TYPE_SCROLL_RL;
            if (type == BaseDanmaku.TYPE_FIX_BOTTOM && !DanmuHelper.isShowBottom()) return null;
            if (type == BaseDanmaku.TYPE_FIX_TOP && !DanmuHelper.isShowTop()) return null;
            if (type == BaseDanmaku.TYPE_SCROLL_RL && !DanmuHelper.isShowScroll()) return null;
            if (type == BaseDanmaku.TYPE_SCROLL_LR && !DanmuHelper.isShowReverse()) return null;
            BaseDanmaku item = mContext.mDanmakuFactory.createDanmaku(type, mContext);
            if (item == null) return null;
            long time = (long) (Float.parseFloat(values[0]) * 1000);
            // Some Node/DanDanPlay sources use p=time,mode,color,userId,...
            // while the Bilibili XML layout is p=time,mode,size,color,... .
            // Detect the former instead of treating the color as a gigantic text size
            // and the user id as a color (which makes every item fail conversion).
            String sizeValue = values[2].trim();
            String colorValue = values[3].trim();
            if (looksLikeColor(sizeValue) || looksLikeUserId(colorValue)) {
                colorValue = sizeValue;
                sizeValue = "25";
            }
            float parsedSize = Float.parseFloat(sizeValue);
            if (Float.isNaN(parsedSize) || Float.isInfinite(parsedSize) || parsedSize <= 0f) parsedSize = 25f;
            float size = parsedSize * Math.max(1.0f, mDispDensity - 0.6f);
            // 始终保存原色：随机/渐变配色在绘制时由 StyledCacheStuffer 套用
            int color = parseColor(colorValue);
            item.setTime(time);
            item.setTimer(mTimer);
            item.textSize = size;
            item.textColor = color;
            item.textShadowColor = color <= Color.BLACK ? Color.WHITE : Color.BLACK;
            item.flags = mContext.mGlobalFlagValues;
            item.index = index++;
            DanmakuUtils.fillText(item, decodeXmlString(data.getText()));
            if (item.getType() == BaseDanmaku.TYPE_SPECIAL
                    && data.getText().startsWith("[")
                    && data.getText().endsWith("]")
                    && !setSpecial(item)) {
                return null;
            }
            return item;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static int parseType(String value) {
        int type;
        try {
            type = Math.round(Float.parseFloat(value.trim()));
        } catch (Throwable ignored) {
            type = 1;
        }
        // 0 is used by a few sources for ordinary scrolling comments.
        if (type <= 0) type = 1;
        // DFM supports the Bilibili modes 1..7. Unknown modes are safest as scroll.
        return type >= 1 && type <= 7 ? type : BaseDanmaku.TYPE_SCROLL_RL;
    }

    static boolean looksLikeColor(String value) {
        String text = value == null ? "" : value.trim();
        if (text.startsWith("#") || text.startsWith("0x") || text.startsWith("0X")) return true;
        try {
            return Long.parseLong(text) > 255L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean looksLikeUserId(String value) {
        String text = value == null ? "" : value.trim();
        try {
            // In the alternate layout this slot is usually a uid, while a color is
            // always a 24-bit RGB value.
            return Long.parseLong(text) > 0x00ffffffL;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static int parseColor(String value) {
        String text = value == null ? "" : value.trim();
        try {
            long color;
            if (text.startsWith("#")) {
                color = Long.parseLong(text.substring(1), 16);
            } else if (text.startsWith("0x") || text.startsWith("0X")) {
                color = Long.parseLong(text.substring(2), 16);
            } else {
                color = Long.parseLong(text);
            }
            return (int) ((0x00000000ff000000L | color) & 0x00000000ffffffffL);
        } catch (Throwable ignored) {
            return Color.WHITE;
        }
    }

    private boolean setSpecial(BaseDanmaku item) {
        String[] textArr;
        try {
            JSONArray jsonArray = new JSONArray(item.text);
            textArr = new String[jsonArray.length()];
            for (int i = 0; i < textArr.length; i++) {
                textArr[i] = jsonArray.getString(i);
            }
        } catch (JSONException e) {
            return false;
        }
        if (textArr.length < 5 || TextUtils.isEmpty(textArr[4])) return false;
        try {
            DanmakuUtils.fillText(item, textArr[4]);
            float beginX = Float.parseFloat(textArr[0]);
            float beginY = Float.parseFloat(textArr[1]);
            float endX = beginX;
            float endY = beginY;
            String[] alphaArr = textArr[2].split("-");
            int beginAlpha = (int) (AlphaValue.MAX * Float.parseFloat(alphaArr[0]));
            int endAlpha = alphaArr.length > 1
                    ? (int) (AlphaValue.MAX * Float.parseFloat(alphaArr[1]))
                    : beginAlpha;
            long alphaDuration = (long) (Float.parseFloat(textArr[3]) * 1000);
            long translationDuration = alphaDuration;
            long translationStartDelay = 0;
            float rotateY = 0;
            float rotateZ = 0;
            if (textArr.length >= 7) {
                rotateZ = Float.parseFloat(textArr[5]);
                rotateY = Float.parseFloat(textArr[6]);
            }
            if (textArr.length >= 11) {
                endX = Float.parseFloat(textArr[7]);
                endY = Float.parseFloat(textArr[8]);
                if (!TextUtils.isEmpty(textArr[9])) translationDuration = Long.parseLong(textArr[9]);
                if (!TextUtils.isEmpty(textArr[10])) translationStartDelay = (long) Float.parseFloat(textArr[10]);
            }
            if (isPercentageNumber(textArr[0])) beginX *= DanmakuFactory.BILI_PLAYER_WIDTH;
            if (isPercentageNumber(textArr[1])) beginY *= DanmakuFactory.BILI_PLAYER_HEIGHT;
            if (textArr.length >= 8 && isPercentageNumber(textArr[7])) endX *= DanmakuFactory.BILI_PLAYER_WIDTH;
            if (textArr.length >= 9 && isPercentageNumber(textArr[8])) endY *= DanmakuFactory.BILI_PLAYER_HEIGHT;
            item.duration = new Duration(alphaDuration);
            item.rotationZ = rotateZ;
            item.rotationY = rotateY;
            mContext.mDanmakuFactory.fillTranslationData(item, beginX, beginY, endX, endY,
                    translationDuration, translationStartDelay, scaleX, scaleY);
            mContext.mDanmakuFactory.fillAlphaData(item, beginAlpha, endAlpha, alphaDuration);
            if (textArr.length >= 12 && "true".equalsIgnoreCase(textArr[11])) {
                item.textShadowColor = Color.TRANSPARENT;
            }
            if (textArr.length >= 14) {
                ((SpecialDanmaku) item).isQuadraticEaseOut = "0".equals(textArr[13]);
            }
            if (textArr.length >= 15 && !TextUtils.isEmpty(textArr[14])) {
                fillLinePath(item, textArr[14]);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void fillLinePath(BaseDanmaku item, String motionPathString) {
        String motionPath = motionPathString.substring(1);
        if (TextUtils.isEmpty(motionPath)) return;
        String[] pointStrArray = motionPath.split("L");
        float[][] points = new float[pointStrArray.length][2];
        for (int i = 0; i < pointStrArray.length; i++) {
            String[] pointArray = pointStrArray[i].split(",");
            if (pointArray.length < 2) return;
            points[i][0] = Float.parseFloat(pointArray[0]);
            points[i][1] = Float.parseFloat(pointArray[1]);
        }
        DanmakuFactory.fillLinePathData(item, points, scaleX, scaleY);
    }

    static boolean isPercentageNumber(String number) {
        return number != null && number.contains(".");
    }

    static String decodeXmlString(String text) {
        if (TextUtils.isEmpty(text)) return "";
        if (text.indexOf('&') < 0) return text;
        return text.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&gt;", ">")
                .replace("&lt;", "<");
    }
}
