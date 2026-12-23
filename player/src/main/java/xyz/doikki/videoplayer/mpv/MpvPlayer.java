package xyz.doikki.videoplayer.mpv;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.util.Map;

import dev.jdtech.mpv.MPVLib;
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
        synchronized (mRecentWarn) { mRecentWarn.clear(); }
        if (mMpv == null) return;
        StringBuilder fields = new StringBuilder();
        String format = "";
        StringBuilder headerKeys = new StringBuilder();
        // 先清上个源的 UA/Referer，避免残留串到新源
        mMpv.setPropertyString("user-agent", "");
        mMpv.setPropertyString("referrer", "");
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
                if ("User-Agent".equalsIgnoreCase(key)) {
                    mMpv.setPropertyString("user-agent", value);
                    continue;
                }
                if ("Referer".equalsIgnoreCase(key) || "Referrer".equalsIgnoreCase(key)) {
                    // 只走 mpv 专用 referrer 选项（分片也带）；不再重复塞 header-fields，
                    // 否则 ffmpeg 发两个 Referer 头，本地代理（127.0.0.1）严格校验直接拒开流
                    mMpv.setPropertyString("referrer", value);
                    continue;
                }
                if (fields.length() > 0) fields.append(',');
                // http-header-fields 是逗号分隔的 list 选项：先转义反斜杠再转义逗号，
                // 否则 Cookie 等含逗号/反斜杠的值会被拆成假头导致代理 400
                fields.append(key).append(": ")
                        .append(value.replace("\\", "\\\\").replace(",", "\\,"));
            }
        }
        mMpv.setPropertyString("http-header-fields", fields.toString());
        // 本地代理 m3u8 地址无 .m3u8 后缀（如 127.0.0.1/proxy?kind=m3u8），
        // mpv 靠探测可能不按 HLS 打开而直接 END_FILE_ERROR；按 TVBox-Format/地址强制 demuxer
        boolean hls = format.equals("hls") || format.contains("mpegurl") || format.contains("m3u8")
                || (path != null && (path.contains("kind=m3u8") || path.toLowerCase(java.util.Locale.ROOT).contains(".m3u8")));
        mMpv.setPropertyString("demuxer-lavf-format", hls ? "hls" : "");
        PlaybackEventLog.log("MPV 源 format=" + (format.isEmpty() ? "无" : format)
                + " hls=" + hls + " 请求头=" + (headerKeys.length() == 0 ? "无" : headerKeys));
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
            PlaybackEventLog.setLastErrorDetail(detail.toString());
            post(() -> {
                if (mPlayerEventListener != null) mPlayerEventListener.onError();
            });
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
