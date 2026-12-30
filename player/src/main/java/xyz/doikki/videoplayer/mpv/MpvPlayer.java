package xyz.doikki.videoplayer.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import dev.jdtech.mpv.MPVLib;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import xyz.doikki.videoplayer.player.AbstractPlayer;
import xyz.doikki.videoplayer.player.PlaybackEventLog;

/**
 * MPV 内核（libmpv）。字幕走 MPV 内置渲染，不接 EXO/IJK 的字幕链路。
 * 事件常量取自 mpv client.h：MPV_EVENT_FILE_LOADED=8、PLAYBACK_RESTART=21、
 * END_FILE reason: EOF=0、STOP=2、ERROR=4。
 */
public class MpvPlayer extends AbstractPlayer implements MPVLib.EventObserver, MPVLib.LogObserver {

    private static final int EVENT_FILE_LOADED = 8;
    private static final int EVENT_PLAYBACK_RESTART = 21;
    private static final int END_FILE_EOF = 0;
    private static final int END_FILE_ERROR = 4;
    // mpv format: NONE=0 STRING=1 FLAG=3 INT64=4 DOUBLE=5
    private static final int FORMAT_FLAG = 3;
    private static final int FORMAT_INT64 = 4;
    private static final int FORMAT_DOUBLE = 5;

    private static volatile boolean sCaChecked;
    private static volatile Thread sReleaseThread;
    private static volatile String sCaPath;
    private static volatile String sConfigDir;

    private final Context mAppContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private MPVLib mMpv;
    private Surface mSurface;
    private String mPath;
    private volatile boolean mPrepared;
    private volatile boolean mReleased;
    private volatile boolean mBuffering;
    private volatile boolean mSeekPending;
    private float mSpeed = 1f;
    private volatile boolean mHwFallbackTried;
    private volatile boolean mStreamRetryTried;
    private volatile boolean mHls;
    private Map<String, String> mHeaders;
    private String mPlayPath;
    private HlsRelay mRelay;
    private String mUserAgent;
    private String mReferer;
    private final java.util.ArrayDeque<String> mRecentWarn = new java.util.ArrayDeque<>();
    private int mVideoWidth;
    private int mVideoHeight;
    // 画面冻住降级阶梯（有声音、画面不动），照默影视默认直出优先：
    // 0 直出 gpu（mediacodec 零拷贝）-> 1 copy gpu -> 2 embed 直出 Surface
    // -> 3 软解 gpu。copy 每帧回读 3840x1920 必然吃力，不再作默认。
    // 判定不能用 estimated-frame-number：它由 fps 与时间戳估算，声音在走它就涨，
    // vo/解码冻住也测不出来（run117 新聊斋 3840x1920 仍冻就是这个原因）。
    // 改用真实信号：avsync 偏离、estimated-vf-fps 塌陷、vo/解码丢帧激增，
    // 任一持续两个采样周期（约 3 秒）判定冻帧。降级阶梯先不持久化，
    // 健康播放两个周期后才存，避免把没验证的阶梯（尤其软解）钉死给下一集。
    private volatile int mStage = -1;
    private volatile boolean mStageProven = true;
    private long mWatchLastPos = -1;
    private long mWatchLastDrop = -1;
    private int mFreezeCount;
    private int mHealthyCount;
    private long mSeekPendingSince;
    private boolean mSoftStageRecovered;
    private int mSurfaceWidth;
    private int mSurfaceHeight;
    private volatile boolean mPendingPrepare;
    private final Runnable mPrepareFallback = () -> {
        if (mPendingPrepare && !mReleased) {
            mPendingPrepare = false;
            PlaybackEventLog.log("MPV 等 Surface 超时，先起播");
            doPrepareAsync();
        }
    };
    private final Runnable mFreezeWatchdog = new Runnable() {
        @Override public void run() {
            if (mReleased || mMpv == null) return;
            try {
                // seek 后 PLAYBACK_RESTART 迟迟不来（冻帧时可能不来）不能
                // 永久挡住看门狗：超过 5 秒视为 seek 已结束，恢复判定。
                if (mSeekPending && mSeekPendingSince > 0
                        && System.currentTimeMillis() - mSeekPendingSince > 5000) {
                    mSeekPending = false;
                }
                Boolean pausedCache = mMpv.getPropertyBoolean("paused-for-cache");
                if (!mPrepared || mSeekPending || !isPlaying() || Boolean.TRUE.equals(pausedCache)) {
                    mWatchLastPos = -1; mWatchLastDrop = -1; mFreezeCount = 0;
                } else {
                    long pos = getCurrentPosition();
                    Double avsync = mMpv.getPropertyDouble("avsync");
                    Double vfFps = mMpv.getPropertyDouble("estimated-vf-fps");
                    Long voDrop = mMpv.getPropertyLong("frame-drop-count");
                    Long decDrop = mMpv.getPropertyLong("decoder-frame-drop-count");
                    long drop = (voDrop == null ? 0 : voDrop) + (decDrop == null ? 0 : decDrop);
                    boolean frozen = false;
                    if (mWatchLastPos >= 0 && pos - mWatchLastPos > 1000) {
                        long dropDelta = mWatchLastDrop >= 0 ? drop - mWatchLastDrop : 0;
                        frozen = (avsync != null && Math.abs(avsync) >= 1.0)
                                || (vfFps != null && vfFps > 0 && vfFps < 2.0)
                                || dropDelta >= 24;
                        if (frozen) {
                            PlaybackEventLog.log("MPV 疑似冻帧 avsync=" + avsync
                                    + " vfFps=" + vfFps + " dropDelta=" + dropDelta
                                    + " stage=" + stage());
                        }
                    }
                    mWatchLastPos = pos;
                    mWatchLastDrop = drop;
                    if (frozen) {
                        mHealthyCount = 0;
                        if (++mFreezeCount >= 2) {
                            mFreezeCount = 0; mWatchLastPos = -1; mWatchLastDrop = -1;
                            if (stage() < 3) {
                                applyDegradeStage(stage() + 1);
                                return; // 重载后 FILE_LOADED 重新起看门狗
                            }
                            // 阶梯用完仍冻：清掉持久化阶梯，下一集从直出重试，
                            // 不让软解阶梯把后续所有播放钉死。
                            PlaybackEventLog.log("MPV 画面冻住，降级阶梯已用完");
                            try {
                                mAppContext.getSharedPreferences("ysc_mpv", Context.MODE_PRIVATE)
                                        .edit().putInt("stage_mobile_v3", 0).apply();
                            } catch (Throwable ignored) {}
                            // 不 return 停表：继续采样，画面恢复/换集后还能判定
                        }
                    } else {
                        mFreezeCount = 0;
                        if (!mStageProven && ++mHealthyCount >= 2) {
                            mStageProven = true;
                            try {
                                mAppContext.getSharedPreferences("ysc_mpv", Context.MODE_PRIVATE)
                                        .edit().putInt("stage_mobile_v3", stage()).apply();
                            } catch (Throwable ignored) {}
                            PlaybackEventLog.log("MPV 降级阶梯 " + stage() + " 验证可播，已记住");
                        }
                    }
                }
            } catch (Throwable ignored) {}
            mMain.postDelayed(this, 1500);
        }
    };

    private int stage() {
        if (mStage < 0) {
            try {
                mStage = Math.max(0, Math.min(3,
                        mAppContext.getSharedPreferences("ysc_mpv", Context.MODE_PRIVATE)
                                .getInt("stage_mobile_v3", 0)));
            } catch (Throwable t) { mStage = 0; }
        }
        return mStage;
    }

    private static String voForStage(int stage) {
        return stage == 2 ? "mediacodec_embed" : "gpu";
    }

    private static String hwdecForStage(int stage) {
        switch (stage) {
            case 1: return "mediacodec-copy";
            case 2: return "mediacodec";
            case 3: return "no";
            default: return "mediacodec,mediacodec-copy";
        }
    }

    /** 画面冻住时换 vo/hwdec 组合带进度重载；先摘 CPU 滤镜防回读继续冻。 */
    private void applyDegradeStage(int newStage) {
        mStage = Math.max(0, Math.min(3, newStage));
        mStageProven = false;
        mHealthyCount = 0;
        if (mMpv == null || TextUtils.isEmpty(mPath)) return;
        long pos = getCurrentPosition();
        PlaybackEventLog.log("MPV 画面冻住，降级到阶梯 " + mStage
                + " vo=" + voForStage(mStage) + " hwdec=" + hwdecForStage(mStage));
        try { mMpv.command(new String[]{"vf", "remove", "@lut"}); } catch (Throwable ignored) {}
        try { mMpv.detachSurface(); } catch (Throwable ignored) {}
        mMpv.setPropertyString("vo", voForStage(mStage));
        mMpv.setPropertyString("gpu-dumb-mode", "yes");
        mMpv.setPropertyString("hwdec", hwdecForStage(mStage));
        mMpv.setPropertyString("framedrop", "decoder+vo");
        if (mSurface != null && mSurface.isValid()) {
            try { mMpv.attachSurface(mSurface); } catch (Throwable ignored) {}
        }
        if (pos > 0 && !isLive()) {
            mMpv.setPropertyString("start", String.valueOf(pos / 1000.0));
        }
        mPrepared = false;
        mHwFallbackTried = mStage >= 3;
        mMpv.setPropertyBoolean("pause", false);
        mMpv.command(new String[]{"loadfile",
                mPlayPath != null ? mPlayPath : mPath, "replace"});
        // FILE_LOADED 正常会重启看门狗；重载卡住没走到时靠这个兜底续上，
        // 不能让看门狗随一次失败的降级永久停掉。
        mMain.removeCallbacks(mFreezeWatchdog);
        mMain.postDelayed(mFreezeWatchdog, 6000);
    }

    private void startFreezeWatchdog() {
        mMain.removeCallbacks(mFreezeWatchdog);
        mWatchLastPos = -1; mWatchLastDrop = -1; mFreezeCount = 0; mHealthyCount = 0;
        mMain.postDelayed(mFreezeWatchdog, 1500);
    }

    public MpvPlayer(Context context) {
        mAppContext = context.getApplicationContext();
    }

    @Override
    public void initPlayer() {
        mReleased = false;
        ensureCaCert();
        // 上一个 MPV 实例的 destroy 在后台线程跑：没销毁完就 create 新实例，
        // 两个 libmpv 实例同进程并存切内核时原生层闪退。先等它收尾（最多 3 秒）。
        Thread releasing = sReleaseThread;
        if (releasing != null && releasing != Thread.currentThread()) {
            try { releasing.join(3000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try {
            mMpv = MPVLib.create(mAppContext);
            setOptions();
            mMpv.init();
            mMpv.addObserver(this);
            // mpv 内部日志（warn 及以上）进诊断事件流水，定位打开失败原因
            mMpv.addLogObserver(this);
            mMpv.requestLogMessages("warn");
            mMpv.observeProperty("pause", FORMAT_FLAG);
            mMpv.observeProperty("paused-for-cache", FORMAT_FLAG);
            mMpv.observeProperty("cache-buffering-state", FORMAT_INT64);
            mMpv.observeProperty("video-params/w", FORMAT_INT64);
            mMpv.observeProperty("video-params/h", FORMAT_INT64);
            mMpv.observeProperty("duration", FORMAT_DOUBLE);
            if (mSurface != null && mSurface.isValid()) {
                mMpv.attachSurface(mSurface);
            }
        } catch (Throwable t) {
            // 原生库缺失/插件没挂上等初始化失败不能崩进程：停在详情提示换内核。
            PlaybackEventLog.log("MPV 初始化失败: " + t);
            mMpv = null;
            mPrepared = false;
            post(() -> {
                if (mPlayerEventListener != null) mPlayerEventListener.onError();
            });
        }
    }


    /**
     * 照默影视带 CA 包：assets/cacert.pem（Mozilla 根证书包）启动解到 files/mpv，
     * 供 tls-ca-file / config-dir 使用。libmpv 自带 curl 无系统 CA，
     * 没这包 https 直链校验必失败（error=-13）。每进程核对一次，
     * 内容与包内不一致（升级换包）才重写；失败不阻断播放，走关校验兜底。
     */
    private void ensureCaCert() {
        if (sCaChecked) return;
        synchronized (MpvPlayer.class) {
            if (sCaChecked) return;
            try {
                File dir = new File(mAppContext.getFilesDir(), "mpv");
                if (!dir.exists()) dir.mkdirs();
                sConfigDir = dir.getAbsolutePath();
                File dst = new File(dir, "cacert.pem");
                byte[] bundled;
                try (InputStream in = mAppContext.getAssets().open("cacert.pem");
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    bundled = out.toByteArray();
                }
                boolean same = false;
                if (dst.isFile() && dst.length() == bundled.length) {
                    try (InputStream in = new FileInputStream(dst)) {
                        byte[] old = new byte[bundled.length];
                        int off = 0, n;
                        while (off < old.length && (n = in.read(old, off, old.length - off)) > 0) off += n;
                        same = off == old.length && java.util.Arrays.equals(old, bundled);
                    }
                }
                if (!same) {
                    File tmp = new File(dir, "cacert.pem.tmp");
                    try (OutputStream out = new FileOutputStream(tmp)) {
                        out.write(bundled);
                    }
                    if (!tmp.renameTo(dst)) {
                        try (OutputStream out = new FileOutputStream(dst)) {
                            out.write(bundled);
                        }
                        tmp.delete();
                    }
                }
                if (dst.isFile() && dst.length() > 0) sCaPath = dst.getAbsolutePath();
            } catch (Exception ignored) {
                // 解包失败：sCaPath 保持 null，setOptions/applyHeaders 自动关校验兜底
            }
            sCaChecked = true;
        }
    }

    @Override
    public void setOptions() {
        if (mMpv == null) return;
        mMpv.setOptionString("vo", voForStage(stage()));
        mMpv.setOptionString("gpu-context", "android");
        mMpv.setOptionString("opengl-es", "yes");
        // 关高级 GPU 特性只做基本缩放合成（与电视端一致）：本端缩放/去带/
        // 下采样修正本来就全关，dumb 模式不损失画质，只降 vo 负载，
        // 防 3840x1920 这类大画面 copy 回读+GPU 重绘带不动冻帧。
        mMpv.setOptionString("gpu-dumb-mode", "yes");
        // 照默影视：直出零拷贝优先，失败自动换 copy，再不行 mpv 内部回退软解。
        mMpv.setOptionString("hwdec", hwdecForStage(stage()));
        mMpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1,avs3");
        mMpv.setOptionString("force-window", "no");
        mMpv.setOptionString("scale", "bilinear");
        mMpv.setOptionString("cscale", "bilinear");
        mMpv.setOptionString("dscale", "bilinear");
        mMpv.setOptionString("correct-downscaling", "no");
        mMpv.setOptionString("linear-downscaling", "no");
        mMpv.setOptionString("sigmoid-upscaling", "no");
        mMpv.setOptionString("deband", "no");
        mMpv.setOptionString("video-sync", "audio");
        // decoder+vo：解码跟不上时丢迟帧追声音，只丢 vo 会冻帧有声
        mMpv.setOptionString("framedrop", "decoder+vo");
        mMpv.setOptionString("idle", "yes");
        mMpv.setOptionString("keep-open", "no");
        mMpv.setOptionString("cache", "yes");
        mMpv.setOptionString("demuxer-max-bytes", "64MiB");
        mMpv.setOptionString("demuxer-max-back-bytes", "32MiB");
        // 内置字幕渲染；外挂字幕由上层后续单独接 sub-add
        // 音频输出显式声明：不写死时个别机型默认 ao 选错/初始化失败会
        // 有画面没声音（Emby MKV 的 DTS/AC3 5.1 尤其明显）；声道 auto-safe
        // 按设备能力下混，5.1 音轨在手机扬声器/耳机上也能出声。
        mMpv.setOptionString("ao", "audiotrack,opensles");
        mMpv.setOptionString("audio-channels", "auto-safe");
        mMpv.setOptionString("ad-lavc-downmix", "yes");
        mMpv.setOptionString("aid", "auto");
        mMpv.setOptionString("sub-auto", "fuzzy");
        mMpv.setOptionString("subs-fallback", "yes");
        // 照默影视：config-dir 指 files/mpv，tls-ca-file 指解出的 cacert.pem，
        // tls-verify 默认开（正常 https 直链正经校验）；网盘/CDN 直链证书与域名
        // 对不上（IP 证书/自签/过期）校验失败开流报错时，重试兜底关校验。
        if (sConfigDir != null) mMpv.setOptionString("config-dir", sConfigDir);
        if (sCaPath != null) mMpv.setOptionString("tls-ca-file", sCaPath);
        mMpv.setOptionString("tls-verify", sCaPath != null ? "yes" : "no");
        // http(s) 默认走 libcurl（mpv 0.42+）；开流失败重试时关掉换 FFmpeg 网络栈
        mMpv.setOptionString("curl-enabled", "yes");
    }

    @Override
    public void setDataSource(String path, Map<String, String> headers) {
        PlaybackEventLog.clear();
        PlaybackEventLog.log("设置播放源（MPV 内核）");
        stopRelay();
        mSoftStageRecovered = false;
        mPath = path;
        mPlayPath = path;
        mPrepared = false;
        mHwFallbackTried = false;
        mStreamRetryTried = false;
        synchronized (mRecentWarn) { mRecentWarn.clear(); }
        mHeaders = headers == null ? null : new LinkedHashMap<>(headers);
        mUserAgent = null;
        mReferer = null;
        String format = "";
        StringBuilder headerKeys = new StringBuilder();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey() == null ? null : entry.getKey().trim();
                String value = entry.getValue() == null ? null : entry.getValue().trim();
                if (key == null || key.isEmpty() || value == null || value.isEmpty()) continue;
                if ("TVBox-Format".equalsIgnoreCase(key)) {
                    format = value.toLowerCase(java.util.Locale.ROOT);
                    continue;
                }
                if (headerKeys.length() > 0) headerKeys.append('/');
                headerKeys.append(key);
                if ("User-Agent".equalsIgnoreCase(key)) mUserAgent = value;
                if ("Referer".equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key)) mReferer = value;
            }
        }
        // 本地代理 m3u8 地址无 .m3u8 后缀（如 127.0.0.1/proxy?kind=m3u8），
        // mpv 靠探测可能不按 HLS 打开而直接 END_FILE_ERROR；按 TVBox-Format/地址强制 demuxer
        mHls = format.equals("hls") || format.contains("mpegurl") || format.contains("m3u8")
                || (path != null && (path.contains("kind=m3u8") || path.toLowerCase(java.util.Locale.ROOT).contains(".m3u8")));
        if (mMpv == null) return;
        mMpv.setPropertyString("demuxer-lavf-format", mHls ? "hls" : "");
        applyHeaders(false);
        PlaybackEventLog.log("MPV 源 format=" + (format.isEmpty() ? "无" : format)
                + " hls=" + mHls + " 请求头=" + (headerKeys.length() == 0 ? "无" : headerKeys));
    }

    /**
     * 请求头对齐 EXO（OkHttp）实际发出的头集。EXO 与 MPV 线上差异：
     * EXO 无 UA 时 OkHttp 自动发 okhttp/3.12.11，MPV 之前清成空串可能发空 UA 被本地代理拒；
     * ffmpeg 默认多发 Icy-MetaData/Range，代理转发校验时可能拒；解析头里的
     * Accept-Encoding/Connection/Host/Range 等逐跳头 OkHttp 会覆盖或自动解压，ffmpeg 照单全收会出问题。
     * variant=true 为开流失败后的第二种发法：Referer 改走 header-fields（防 referrer 选项
     * 未被 lavf HLS 转发）、关持久连接重连。
     */
    private void applyHeaders(boolean variant) {
        if (mMpv == null) return;
        StringBuilder fields = new StringBuilder();
        if (mHeaders != null) {
            for (Map.Entry<String, String> entry : mHeaders.entrySet()) {
                String key = entry.getKey() == null ? null : entry.getKey().trim();
                String value = entry.getValue() == null ? null : entry.getValue().trim();
                if (key == null || key.isEmpty() || value == null || value.isEmpty()) continue;
                if ("TVBox-Format".equalsIgnoreCase(key) || "User-Agent".equalsIgnoreCase(key)) continue;
                if ("Referer".equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key)) {
                    if (!variant) continue;
                    key = "Referer";
                }
                // 逐跳/自动协商头不透传，与 OkHttp 行为一致
                if ("Accept-Encoding".equalsIgnoreCase(key) || "Connection".equalsIgnoreCase(key)
                        || "Host".equalsIgnoreCase(key) || "Range".equalsIgnoreCase(key)
                        || "Content-Length".equalsIgnoreCase(key) || "Transfer-Encoding".equalsIgnoreCase(key)) continue;
                if (fields.length() > 0) fields.append(',');
                fields.append(key).append(": ")
                        .append(value.replace("\\", "\\\\").replace(",", "\\,"));
            }
        }
        mMpv.setPropertyString("user-agent", mUserAgent != null ? mUserAgent : "okhttp/3.12.11");
        mMpv.setPropertyString("referrer", !variant && mReferer != null ? mReferer : "");
        mMpv.setPropertyString("http-header-fields", fields.toString());
        // 首发：带 CA 包正经校验（tls-verify 开 + tls-ca-file，lavf 侧 ca_file）；
        // 重试兜底：关校验（tls_verify=0）+ 关 libcurl 换 FFmpeg 网络栈，
        // 证书对不上的网盘/CDN 直链靠这条打开。无 CA 包时首发也直接关校验。
        boolean verify = !variant && sCaPath != null;
        if (sCaPath != null) mMpv.setPropertyString("tls-ca-file", sCaPath);
        mMpv.setPropertyString("tls-verify", verify ? "yes" : "no");
        mMpv.setPropertyString("curl-enabled", variant ? "no" : "yes");
        String tlsOpt = verify ? "ca_file=" + sCaPath : "tls_verify=0";
        if (mHls) {
            mMpv.setPropertyString("demuxer-lavf-o", variant
                    ? tlsOpt + ",reconnect=1,reconnect_streamed=1,reconnect_delay_max=5,http_persistent=0"
                    : tlsOpt + ",icy=0,seekable=0,reconnect=1,reconnect_streamed=1,reconnect_delay_max=5");
        } else {
            mMpv.setPropertyString("demuxer-lavf-o",
                    tlsOpt + ",reconnect=1,reconnect_streamed=1,reconnect_delay_max=5");
        }
    }

    /** MPV 开流最终失败时用与 EXO 相同的 OkHttp 头集预取一次，把 HTTP 状态附到报错里定界 */
    private String prefetchDiagnostic() {
        try {
            Request.Builder builder = new Request.Builder().url(mPath);
            builder.header("User-Agent", mUserAgent != null ? mUserAgent : "okhttp/3.12.11");
            if (mReferer != null) builder.header("Referer", mReferer);
            if (mHeaders != null) {
                for (Map.Entry<String, String> entry : mHeaders.entrySet()) {
                    String key = entry.getKey() == null ? null : entry.getKey().trim();
                    String value = entry.getValue() == null ? null : entry.getValue().trim();
                    if (key == null || key.isEmpty() || value == null || value.isEmpty()) continue;
                    if ("TVBox-Format".equalsIgnoreCase(key) || "User-Agent".equalsIgnoreCase(key)
                            || "Referer".equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key)
                            || "Accept-Encoding".equalsIgnoreCase(key) || "Connection".equalsIgnoreCase(key)
                            || "Host".equalsIgnoreCase(key) || "Range".equalsIgnoreCase(key)) continue;
                    builder.header(key, value);
                }
            }
            OkHttpClient client = new OkHttpClient.Builder()
                    .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build();
            try (Response response = client.newCall(builder.build()).execute()) {
                String head = "";
                if (response.body() != null) {
                    try (InputStream in = response.body().byteStream()) {
                        byte[] buf = new byte[64];
                        int n = in.read(buf);
                        if (n > 0) head = new String(buf, 0, n, "UTF-8");
                    }
                }
                return "预取 HTTP " + response.code()
                        + " CT=" + response.header("Content-Type", "无")
                        + " m3u8头=" + (head.startsWith("#EXTM3U") ? "是" : "否");
            }
        } catch (Throwable e) {
            return "预取失败 " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    @Override
    public void setDataSource(AssetFileDescriptor fd) {
        // MPV 不支持 AssetFileDescriptor 数据源
        if (mPlayerEventListener != null) mPlayerEventListener.onError();
    }

    @Override
    public void prepareAsync() {
        // 照默影视：等 Surface 就绪再 loadfile，硬解在无 Surface 时初始化
        // 后 attach 不重绘会首帧冻住有声；3 秒等不到兜底起播（后台/纯音频）。
        if (mMpv != null && !TextUtils.isEmpty(mPath)
                && (mSurface == null || !mSurface.isValid())) {
            mPendingPrepare = true;
            mMain.removeCallbacks(mPrepareFallback);
            mMain.postDelayed(mPrepareFallback, 3000);
            return;
        }
        doPrepareAsync();
    }

    private void doPrepareAsync() {
        if (mMpv == null || TextUtils.isEmpty(mPath)) {
            if (mPlayerEventListener != null) mPlayerEventListener.onError();
            return;
        }
        mPrepared = false;
        long start = getStartPosition();
        if (start > 0 && !isLive()) {
            mMpv.setPropertyString("start", String.valueOf(start / 1000.0));
        } else {
            mMpv.setPropertyString("start", "none");
        }
        mMpv.setPropertyBoolean("pause", false);
        mPlayPath = mPath;
        // 本地代理对 mpv/curl 返回 502（EXO 的 OkHttp 能播）：HLS 走应用内 OkHttp 中继，
        // mpv 只连中继，中继带原请求头转发并改写 m3u8 内的分片/子列表/密钥地址
        if (mHls && isLoopbackHttp(mPath)) {
            try {
                mRelay = new HlsRelay(mHeaders, mUserAgent, mReferer);
                mPlayPath = mRelay.urlFor(mPath);
                PlaybackEventLog.log("MPV 本地代理 HLS 走 OkHttp 中继");
            } catch (Throwable e) {
                PlaybackEventLog.log("MPV 中继启动失败，直连: " + e.getMessage());
                mRelay = null;
                mPlayPath = mPath;
            }
        }
        mMpv.command(new String[]{"loadfile", mPlayPath, "replace"});
    }

    private static boolean isLoopbackHttp(String path) {
        if (path == null) return false;
        try {
            URI uri = URI.create(path);
            String host = uri.getHost();
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host));
        } catch (Throwable e) { return false; }
    }

    private void stopRelay() {
        if (mRelay != null) { mRelay.close(); mRelay = null; }
    }

    @Override
    public void start() {
        if (mMpv != null) mMpv.setPropertyBoolean("pause", false);
    }

    @Override
    public void pause() {
        if (mMpv != null) mMpv.setPropertyBoolean("pause", true);
    }

    @Override
    public void stop() {
        if (mMpv != null) mMpv.command(new String[]{"stop"});
        mPrepared = false;
    }

    @Override
    public void reset() {
        mPendingPrepare = false;
        mMain.removeCallbacks(mPrepareFallback);
        mMain.removeCallbacks(mFreezeWatchdog);
        stopRelay();
        if (mMpv != null) mMpv.command(new String[]{"stop"});
        mPrepared = false;
        mBuffering = false;
        mVideoWidth = 0;
        mVideoHeight = 0;
    }

    @Override
    public boolean keepRenderViewOnReset() {
        return true;
    }

    @Override
    public boolean isPlaying() {
        if (mMpv == null || !mPrepared) return false;
        Boolean paused = mMpv.getPropertyBoolean("pause");
        return paused == null || !paused;
    }

    @Override
    public boolean isSeekable() {
        if (!super.isSeekable() || mMpv == null) return false;
        Boolean seekable = mMpv.getPropertyBoolean("seekable");
        return seekable == null ? getDuration() > 0 : seekable;
    }

    /** LUT 调色等上层功能用：向 libmpv 发命令（如 vf add/remove），实例未建好返回 false。 */
    public boolean mpvCommand(String... args) {
        if (mMpv == null || args == null || args.length == 0) return false;
        try {
            mMpv.command(args);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读 libmpv 字符串属性（如 vf 滤镜链）供上层验证命令是否真生效，读不到返回 null。 */
    public String mpvGetPropertyString(String name) {
        if (mMpv == null || name == null) return null;
        try {
            Object value = mMpv.getClass().getMethod("getPropertyString", String.class).invoke(mMpv, name);
            return value == null ? null : value.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void seekTo(long time) {
        if (mMpv == null) return;
        mSeekPending = true;
        mSeekPendingSince = System.currentTimeMillis();
        mMpv.command(new String[]{"seek", String.valueOf(Math.max(0, time) / 1000.0), "absolute+exact"});
    }

    @Override
    public void release() {
        mPendingPrepare = false;
        mMain.removeCallbacks(mPrepareFallback);
        mMain.removeCallbacks(mFreezeWatchdog);
        stopRelay();
        mReleased = true;
        mPrepared = false;
        final MPVLib mpv = mMpv;
        mMpv = null;
        if (mpv == null) return;
        Thread thread = new Thread(() -> {
            try {
                mpv.removeObserver(this);
                mpv.removeLogObserver(this);
                mpv.detachSurface();
                mpv.destroy();
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }, "mpv-release");
        sReleaseThread = thread;
        thread.start();
    }

    @Override
    public long getCurrentPosition() {
        if (mMpv == null) return 0;
        Double pos = mMpv.getPropertyDouble("time-pos");
        return pos == null ? 0 : Math.max(0, (long) (pos * 1000));
    }

    @Override
    public long getDuration() {
        if (mMpv == null) return 0;
        Double duration = mMpv.getPropertyDouble("duration");
        return duration == null ? 0 : Math.max(0, (long) (duration * 1000));
    }

    @Override
    public int getBufferedPercentage() {
        if (mMpv == null) return 0;
        Long state = mMpv.getPropertyLong("cache-buffering-state");
        if (state != null) return (int) Math.max(0, Math.min(100, state));
        Double percent = mMpv.getPropertyDouble("demuxer-cache-time");
        Double duration = mMpv.getPropertyDouble("duration");
        if (percent == null || duration == null || duration <= 0) return 0;
        return (int) Math.max(0, Math.min(100, percent / duration * 100));
    }

    @Override
    public void setSurface(Surface surface) {
        Surface old = mSurface;
        mSurface = surface;
        if (mMpv == null) return;
        if (surface != null && surface.isValid()) {
            // 起播 loadfile 常赶在 Surface 创建前，attach 晚到时 copy/软解
            // 先 detach 再 attach 强制 vo 重绘，防首帧冻住有声；
            // 直出/embed detach/attach 会打冻，只做普通 attach。
            if (mPrepared && old != surface && (stage() == 1 || stage() == 3)) {
                try { mMpv.detachSurface(); } catch (Throwable ignored) {}
            }
            try { mMpv.attachSurface(surface); } catch (Throwable ignored) {}
            applyAndroidSurfaceSize();
            if (mPendingPrepare) {
                mPendingPrepare = false;
                mMain.removeCallbacks(mPrepareFallback);
                doPrepareAsync();
            }
        } else {
            try { mMpv.detachSurface(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void setSurfaceSize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        mSurfaceWidth = width;
        mSurfaceHeight = height;
        applyAndroidSurfaceSize();
    }

    /** 照默影视：显式告诉 vo 窗口尺寸，embed 直出不需要。 */
    private void applyAndroidSurfaceSize() {
        if (mMpv == null || mSurfaceWidth <= 0 || mSurfaceHeight <= 0) return;
        if ("mediacodec_embed".equals(voForStage(stage()))) return;
        try {
            mMpv.setPropertyString("android-surface-size",
                    mSurfaceWidth + "x" + mSurfaceHeight);
        } catch (Throwable ignored) {}
    }

    @Override
    public void setDisplay(SurfaceHolder holder) {
        if (holder != null && holder.getSurfaceFrame() != null) {
            setSurfaceSize(holder.getSurfaceFrame().width(),
                    holder.getSurfaceFrame().height());
        }
        setSurface(holder == null ? null : holder.getSurface());
    }

    @Override
    public void setVolume(float v1, float v2) {
        if (mMpv == null) return;
        float volume = Math.max(v1, v2);
        mMpv.setPropertyDouble("volume", Math.max(0, Math.min(1, volume)) * 100);
        mMpv.setPropertyBoolean("mute", volume <= 0f);
    }

    @Override
    public void setLooping(boolean isLooping) {
        if (mMpv != null) mMpv.setPropertyString("loop-file", isLooping ? "inf" : "no");
    }

    @Override
    public void setSpeed(float speed) {
        mSpeed = speed;
        if (mMpv != null) mMpv.setPropertyDouble("speed", speed);
    }

    @Override
    public float getSpeed() {
        if (mMpv != null) {
            Double speed = mMpv.getPropertyDouble("speed");
            if (speed != null) mSpeed = speed.floatValue();
        }
        return mSpeed;
    }

    @Override
    public long getTcpSpeed() {
        if (mMpv == null) return 0;
        Long speed = mMpv.getPropertyLong("cache-speed");
        return speed == null ? 0 : Math.max(0, speed);
    }

    /** 诊断报告用 */
    public String describePlayerMeta() {
        return "MPV";
    }

    @Override
    public void event(int eventId) {
        if (mReleased) return;
        if (eventId == EVENT_FILE_LOADED) {
            mPrepared = true;
            markStartPositionApplied();
            PlaybackEventLog.log("MPV 起播就绪");
            startFreezeWatchdog();
            post(() -> {
                if (mPlayerEventListener != null) mPlayerEventListener.onPrepared();
            });
        } else if (eventId == EVENT_PLAYBACK_RESTART) {
            if (mSeekPending) {
                mSeekPending = false;
                // seek后重绑Surface强制vo重绘，治间歇黑屏有声
                // 直出/embed 阶梯 detach/attach 会把 vo 打冻，只 copy/软解阶梯重绑
                if (mMpv != null && mSurface != null && mSurface.isValid()
                        && (stage() == 1 || stage() == 3)) {
                    try { mMpv.detachSurface(); mMpv.attachSurface(mSurface); } catch (Throwable ignored) {}
                }
            }
            post(() -> {
                if (mPlayerEventListener != null) {
                    mPlayerEventListener.onInfo(MEDIA_INFO_RENDERING_START, 0);
                }
            });
        }
    }

    @Override
    public void eventEndFile(int reason, int error) {
        if (mReleased) return;
        mPrepared = false;
        if (reason == END_FILE_EOF) {
            post(() -> {
                if (mPlayerEventListener != null) mPlayerEventListener.onCompletion();
            });
        } else if (reason == END_FILE_ERROR) {
            PlaybackEventLog.log("MPV 错误 reason=" + reason + " error=" + error);
            // error=-16 无可播流 / -13 加载失败（TLS 校验、代理拒头集等开流问题），
            // 换第二种头发法（关 TLS 校验+Referer 走 header-fields）重试一次，硬解兜底对它无用
            if ((error == -16 || error == -13) && !mStreamRetryTried && mMpv != null
                    && mPath != null && mPath.startsWith("http")) {
                mStreamRetryTried = true;
                PlaybackEventLog.log("MPV 开流失败，换请求头发法重试");
                applyHeaders(true);
                mMpv.setPropertyBoolean("pause", false);
                mMpv.command(new String[]{"loadfile", mPlayPath != null ? mPlayPath : mPath, "replace"});
                return;
            }
            // 硬解失败兜底：关硬解软解重播一次（带不动是卡，不该直接出错）
            if (!mHwFallbackTried && mMpv != null && !TextUtils.isEmpty(mPath)) {
                mHwFallbackTried = true;
                PlaybackEventLog.log("MPV 硬解失败，切换软解重试");
                long pos = getCurrentPosition();
                if (pos > 0 && !isLive()) {
                    mMpv.setPropertyString("start", String.valueOf(pos / 1000.0));
                }
                mMpv.setPropertyString("hwdec", "no");
                mMpv.setPropertyString("framedrop", "decoder+vo");
                mMpv.setPropertyBoolean("pause", false);
                mMpv.command(new String[]{"loadfile", mPlayPath != null ? mPlayPath : mPath, "replace"});
                return;
            }
            StringBuilder detail = new StringBuilder("MPV error=").append(error);
            synchronized (mRecentWarn) {
                for (String line : mRecentWarn) detail.append('\n').append(line);
            }
            if (mPath != null && mPath.startsWith("http")) {
                // 附 OkHttp（EXO 同头集）预取结果：预取 200 而 MPV 失败=ffmpeg 头集问题，
                // 预取也失败=代理/令牌问题，截图即可定界，不用再猜
                new Thread(() -> {
                    detail.append('\n').append(prefetchDiagnostic());
                    PlaybackEventLog.setLastErrorDetail(detail.toString());
                    post(() -> {
                        if (mPlayerEventListener != null) mPlayerEventListener.onError();
                    });
                }, "mpv-prefetch-diag").start();
            } else {
                PlaybackEventLog.setLastErrorDetail(detail.toString());
                post(() -> {
                    if (mPlayerEventListener != null) mPlayerEventListener.onError();
                });
            }
        }
    }

    @Override
    public void eventProperty(String name, boolean value) {
        if (mReleased || name == null) return;
        if ("paused-for-cache".equals(name)) {
            if (value && !mBuffering) {
                mBuffering = true;
                post(() -> {
                    if (mPlayerEventListener != null) {
                        mPlayerEventListener.onInfo(MEDIA_INFO_BUFFERING_START, 0);
                    }
                });
            } else if (!value && mBuffering) {
                mBuffering = false;
                post(() -> {
                    if (mPlayerEventListener != null) {
                        mPlayerEventListener.onInfo(MEDIA_INFO_BUFFERING_END, 0);
                    }
                });
            }
        }
    }

    @Override
    public void eventProperty(String name, long value) {
        if (mReleased || name == null) return;
        if ("video-params/w".equals(name)) {
            mVideoWidth = (int) value;
            notifyVideoSize();
        } else if ("video-params/h".equals(name)) {
            mVideoHeight = (int) value;
            notifyVideoSize();
        }
    }

    private void notifyVideoSize() {
        final int width = mVideoWidth;
        final int height = mVideoHeight;
        if (width <= 0 || height <= 0) return;
        // 持久化阶梯若已是软解，大画面（3840x1920 级）软解必然冻帧：
        // 每集只救一次，跳回直出硬解重新验证，不被旧阶梯钉死。
        if (stage() == 3 && !mSoftStageRecovered && mPrepared
                && (long) width * height > 4_000_000L) {
            mSoftStageRecovered = true;
            PlaybackEventLog.log("MPV 软解阶梯遇大画面 " + width + "x" + height + "，跳回直出硬解");
            applyDegradeStage(0);
        }
        post(() -> {
            if (mPlayerEventListener != null) mPlayerEventListener.onVideoSizeChanged(width, height);
        });
    }

    @Override
    public void logMessage(String prefix, int level, String text) {
        if (text == null) return;
        String line = text.trim();
        if (line.isEmpty()) return;
        // 只记 warn/error（level<=30），避免流水被刷满
        if (level > 30) return;
        PlaybackEventLog.log("MPV[" + prefix + "] " + line);
        synchronized (mRecentWarn) {
            if (mRecentWarn.size() >= 4) mRecentWarn.pollFirst();
            mRecentWarn.addLast("[" + prefix + "] " + line);
        }
        android.util.Log.w("MpvPlayer", prefix + ": " + line);
    }

    private void post(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            mMain.post(runnable);
        }
    }

    /**
     * 应用内 OkHttp 中继：mpv/curl 直连本地代理被 502，EXO 的 OkHttp 却能播，
     * 故让 mpv 只连本中继，中继用与 EXO 相同的头集转发，并把 m3u8 里
     * 分片/子列表/密钥（URI="..."）地址改写回中继，保证全程走 OkHttp。
     */
    private static final class HlsRelay {
        private final ServerSocket mServer;
        private final ExecutorService mPool;
        private final Map<String, String> mHeaders;
        private final String mUserAgent;
        private final String mReferer;
        private final OkHttpClient mClient;
        private volatile boolean mClosed;

        HlsRelay(Map<String, String> headers, String userAgent, String referer) throws Exception {
            mHeaders = headers == null ? null : new LinkedHashMap<>(headers);
            mUserAgent = userAgent;
            mReferer = referer;
            mClient = new OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build();
            mServer = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            mPool = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "mpv-hls-relay");
                t.setDaemon(true);
                return t;
            });
            Thread accept = new Thread(this::acceptLoop, "mpv-hls-relay-accept");
            accept.setDaemon(true);
            accept.start();
        }

        String urlFor(String upstream) {
            String token = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(upstream.getBytes(StandardCharsets.UTF_8));
            return "http://127.0.0.1:" + mServer.getLocalPort() + "/r?u=" + token;
        }

        void close() {
            mClosed = true;
            try { mServer.close(); } catch (Throwable ignored) {}
            mPool.shutdownNow();
        }

        private void acceptLoop() {
            while (!mClosed) {
                try {
                    Socket socket = mServer.accept();
                    mPool.execute(() -> handle(socket));
                } catch (Throwable e) {
                    if (mClosed) return;
                }
            }
        }

        private void handle(Socket socket) {
            try (Socket s = socket) {
                s.setSoTimeout(30000);
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
                String requestLine = reader.readLine();
                if (requestLine == null) return;
                String[] parts = requestLine.split(" ");
                if (parts.length < 2) return;
                String method = parts[0];
                String target = parts[1];
                String range = null;
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    int colon = line.indexOf(':');
                    if (colon > 0 && "Range".equalsIgnoreCase(line.substring(0, colon).trim())) {
                        range = line.substring(colon + 1).trim();
                    }
                }
                String upstream = decodeTarget(target);
                if (upstream == null) { writeStatus(s, 400, "Bad Request"); return; }
                forward(s, method, upstream, range);
            } catch (Throwable ignored) {
                // mpv 主动断开（seek/切集）属正常，静默
            }
        }

        private String decodeTarget(String target) {
            try {
                int i = target.indexOf("u=");
                if (i < 0) return null;
                String token = target.substring(i + 2);
                int amp = token.indexOf('&');
                if (amp >= 0) token = token.substring(0, amp);
                return new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            } catch (Throwable e) { return null; }
        }

        private void forward(Socket socket, String method, String upstream, String range) throws Exception {
            Request.Builder builder = new Request.Builder().url(upstream);
            builder.header("User-Agent", mUserAgent != null ? mUserAgent : "okhttp/3.12.11");
            if (mReferer != null) builder.header("Referer", mReferer);
            if (mHeaders != null) {
                for (Map.Entry<String, String> entry : mHeaders.entrySet()) {
                    String key = entry.getKey() == null ? null : entry.getKey().trim();
                    String value = entry.getValue() == null ? null : entry.getValue().trim();
                    if (key == null || key.isEmpty() || value == null || value.isEmpty()) continue;
                    if ("TVBox-Format".equalsIgnoreCase(key) || "User-Agent".equalsIgnoreCase(key)
                            || "Referer".equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key)
                            || "Accept-Encoding".equalsIgnoreCase(key) || "Connection".equalsIgnoreCase(key)
                            || "Host".equalsIgnoreCase(key) || "Range".equalsIgnoreCase(key)
                            || "Content-Length".equalsIgnoreCase(key)
                            || "Transfer-Encoding".equalsIgnoreCase(key)) continue;
                    builder.header(key, value);
                }
            }
            if (range != null && !range.isEmpty()) builder.header("Range", range);
            if ("HEAD".equalsIgnoreCase(method)) builder.head();

            try (Response response = mClient.newCall(builder.build()).execute()) {
                String contentType = response.header("Content-Type", "");
                boolean playlist = contentType.toLowerCase(java.util.Locale.ROOT).contains("mpegurl")
                        || upstream.contains("kind=m3u8")
                        || upstream.toLowerCase(java.util.Locale.ROOT).contains(".m3u8");
                OutputStream out = socket.getOutputStream();
                if (playlist && response.isSuccessful() && response.body() != null
                        && !"HEAD".equalsIgnoreCase(method)) {
                    String text = response.body().string();
                    if (text.startsWith("#EXTM3U")) {
                        String base = response.request().url().toString();
                        byte[] body = rewritePlaylist(text, base).getBytes(StandardCharsets.UTF_8);
                        writeHead(out, response.code(), "application/vnd.apple.mpegurl", body.length, null);
                        out.write(body);
                        out.flush();
                        return;
                    }
                    byte[] body = text.getBytes(StandardCharsets.UTF_8);
                    writeHead(out, response.code(), contentType, body.length, null);
                    out.write(body);
                    out.flush();
                    return;
                }
                long length = response.body() != null ? response.body().contentLength() : -1;
                writeHead(out, response.code(),
                        contentType.isEmpty() ? "application/octet-stream" : contentType,
                        length, response.header("Content-Range"));
                if (response.body() != null && !"HEAD".equalsIgnoreCase(method)) {
                    try (InputStream in = response.body().byteStream()) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                }
                out.flush();
            }
        }

        private String rewritePlaylist(String text, String base) {
            StringBuilder sb = new StringBuilder(text.length() + 1024);
            for (String raw : text.split("\n", -1)) {
                String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    sb.append(line).append('\n');
                } else if (trimmed.startsWith("#")) {
                    sb.append(rewriteUriAttribute(line, base)).append('\n');
                } else {
                    sb.append(urlFor(resolve(base, trimmed))).append('\n');
                }
            }
            return sb.toString();
        }

        private String rewriteUriAttribute(String line, String base) {
            int i = line.indexOf("URI=\"");
            if (i < 0) return line;
            int start = i + 5;
            int end = line.indexOf('"', start);
            if (end < 0) return line;
            String uri = line.substring(start, end);
            if (uri.isEmpty() || uri.startsWith("data:")) return line;
            return line.substring(0, start) + urlFor(resolve(base, uri)) + line.substring(end);
        }

        private String resolve(String base, String ref) {
            try {
                return URI.create(base).resolve(ref).toString();
            } catch (Throwable e) {
                return ref;
            }
        }

        private void writeStatus(Socket socket, int code, String text) throws Exception {
            OutputStream out = socket.getOutputStream();
            writeHead(out, code, "text/plain", 0, null);
            out.flush();
        }

        private void writeHead(OutputStream out, int code, String contentType,
                               long length, String contentRange) throws Exception {
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 ").append(code).append(' ')
                    .append(code == 200 ? "OK" : code == 206 ? "Partial Content" : "Status").append("\r\n");
            head.append("Content-Type: ").append(contentType).append("\r\n");
            if (length >= 0) head.append("Content-Length: ").append(length).append("\r\n");
            if (contentRange != null) head.append("Content-Range: ").append(contentRange).append("\r\n");
            head.append("Accept-Ranges: bytes\r\n");
            head.append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        }
    }
}
