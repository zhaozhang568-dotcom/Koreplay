package xyz.doikki.videoplayer.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.io.InputStream;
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

    private final Context mAppContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private MPVLib mMpv;
    private Surface mSurface;
    private String mPath;
    private volatile boolean mPrepared;
    private volatile boolean mReleased;
    private volatile boolean mBuffering;
    private float mSpeed = 1f;
    private volatile boolean mHwFallbackTried;
    private volatile boolean mStreamRetryTried;
    private volatile boolean mHls;
    private Map<String, String> mHeaders;
    private String mUserAgent;
    private String mReferer;
    private final java.util.ArrayDeque<String> mRecentWarn = new java.util.ArrayDeque<>();
    private int mVideoWidth;
    private int mVideoHeight;

    public MpvPlayer(Context context) {
        mAppContext = context.getApplicationContext();
    }

    @Override
    public void initPlayer() {
        mReleased = false;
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
    }

    @Override
    public void setOptions() {
        if (mMpv == null) return;
        mMpv.setOptionString("vo", "gpu");
        mMpv.setOptionString("gpu-context", "android");
        // 硬解链降级：直出失败自动换 copy 模式，再不行 mpv 内部回退软解，
        // 避免 4K HEVC 硬解初始化失败直接 END_FILE_ERROR 黑屏
        mMpv.setOptionString("hwdec", "mediacodec,mediacodec-copy");
        mMpv.setOptionString("hwdec-codecs", "all");
        mMpv.setOptionString("scale", "bilinear");
        mMpv.setOptionString("cscale", "bilinear");
        mMpv.setOptionString("dscale", "bilinear");
        mMpv.setOptionString("correct-downscaling", "no");
        mMpv.setOptionString("linear-downscaling", "no");
        mMpv.setOptionString("sigmoid-upscaling", "no");
        mMpv.setOptionString("deband", "no");
        mMpv.setOptionString("video-sync", "audio");
        mMpv.setOptionString("framedrop", "vo");
        mMpv.setOptionString("idle", "yes");
        mMpv.setOptionString("keep-open", "no");
        mMpv.setOptionString("cache", "yes");
        mMpv.setOptionString("demuxer-max-bytes", "64MiB");
        mMpv.setOptionString("demuxer-max-back-bytes", "32MiB");
        // 内置字幕渲染；外挂字幕由上层后续单独接 sub-add
        mMpv.setOptionString("sub-auto", "fuzzy");
        mMpv.setOptionString("subs-fallback", "yes");
    }

    @Override
    public void setDataSource(String path, Map<String, String> headers) {
        PlaybackEventLog.clear();
        PlaybackEventLog.log("设置播放源（MPV 内核）");
        mPath = path;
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
        if (mHls) {
            mMpv.setPropertyString("demuxer-lavf-o", variant
                    ? "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5,http_persistent=0"
                    : "icy=0,seekable=0,reconnect=1,reconnect_streamed=1,reconnect_delay_max=5");
        } else {
            mMpv.setPropertyString("demuxer-lavf-o", "");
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
        mMpv.command(new String[]{"loadfile", mPath, "replace"});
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

    @Override
    public void seekTo(long time) {
        if (mMpv == null) return;
        mMpv.command(new String[]{"seek", String.valueOf(Math.max(0, time) / 1000.0), "absolute"});
    }

    @Override
    public void release() {
        mReleased = true;
        mPrepared = false;
        final MPVLib mpv = mMpv;
        mMpv = null;
        if (mpv == null) return;
        new Thread(() -> {
            try {
                mpv.removeObserver(this);
                mpv.removeLogObserver(this);
                mpv.detachSurface();
                mpv.destroy();
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }, "mpv-release").start();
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
        mSurface = surface;
        if (mMpv == null) return;
        if (surface != null && surface.isValid()) {
            mMpv.attachSurface(surface);
        } else {
            mMpv.detachSurface();
        }
    }

    @Override
    public void setDisplay(SurfaceHolder holder) {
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
            post(() -> {
                if (mPlayerEventListener != null) mPlayerEventListener.onPrepared();
            });
        } else if (eventId == EVENT_PLAYBACK_RESTART) {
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
            // error=-16 为开流失败（本地代理拒 ffmpeg 头集），换第二种头发法重试一次，硬解兜底对它无用
            if (error == -16 && !mStreamRetryTried && mMpv != null
                    && mPath != null && mPath.startsWith("http")) {
                mStreamRetryTried = true;
                PlaybackEventLog.log("MPV 开流失败，换请求头发法重试");
                applyHeaders(true);
                mMpv.setPropertyBoolean("pause", false);
                mMpv.command(new String[]{"loadfile", mPath, "replace"});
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
                mMpv.command(new String[]{"loadfile", mPath, "replace"});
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
}
