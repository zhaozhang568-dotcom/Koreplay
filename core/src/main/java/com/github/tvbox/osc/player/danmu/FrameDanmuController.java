package com.github.tvbox.osc.player.danmu;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;

import com.github.tvbox.osc.api.DanmakuApi;
import com.github.tvbox.osc.bean.Danmu;
import com.github.tvbox.osc.player.MyVideoView;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.LOG;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import xyz.doikki.videoplayer.player.VideoView;

/**
 * 逐帧引擎的弹幕控制：加载、解析在后台一次做完（整集，不再分批），交给 {@link FrameDanmakuView}；
 * 时钟由弹幕层自己跟着播放器走，这里不需要等起播再 prepare。
 */
public class FrameDanmuController implements DanmuController {

    private final MyVideoView videoView;
    private final DanmuStateListener listener;
    private final FrameDanmakuView view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger loadSeq = new AtomicInteger();
    private ExecutorService executor;
    private String danmuText = "";
    private String danmuTitle = "";
    private String danmuEpisode = "";
    private boolean liveMode;
    /** 弹幕开着但还没加载（关掉再打开、加载被关闭打断）：下一次 startIfReady 补上 */
    private boolean pendingLoad;
    private DanmuLoadController.LoadCallback loadCallback;
    public volatile int lastDanmakuCount;
    public volatile int liveDanmakuCount;

    public FrameDanmuController(MyVideoView videoView, DanmuStateListener listener, FrameDanmakuView view) {
        this.videoView = videoView;
        this.listener = listener;
        this.view = view;
        view.setPlaybackSource(new FrameDanmakuView.PlaybackSource() {
            @Override
            public long positionMs() {
                return videoView == null ? 0L : Math.max(0L, videoView.getCurrentPosition());
            }

            @Override
            public boolean isPlaying() {
                return videoView != null && videoView.isPlaying()
                        && videoView.getCurrentPlayState() != VideoView.STATE_BUFFERING;
            }

            @Override
            public float speed() {
                return videoView == null ? 1f : videoView.getSpeed();
            }
        });
        if (videoView != null) {
            videoView.setDanmuSeekListener(view::notifySeek);
            videoView.setDanmuPlaybackListener(new MyVideoView.DanmuPlaybackListener() {
                @Override
                public void onDanmuPlay() {
                    view.notifyPlay();
                }

                @Override
                public void onDanmuPause() {
                    view.notifyPause();
                }

                @Override
                public void onDanmuSpeed(float speed) {
                    view.notifySpeed(speed);
                }

                @Override
                public void onDanmuRelease() {
                    view.notifyPause();
                }
            });
        }
        view.setConfig(FrameConfig.fromSettings());
        view.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ 加载

    @Override
    public void check(String danmu, String title, String episode) {
        check(danmu, title, episode, null);
    }

    @Override
    public void check(String danmu, String title, String episode, DanmuLoadController.LoadCallback callback) {
        DanmakuApi.cancel();
        loadSeq.incrementAndGet();
        loadCallback = callback;
        danmuText = TextUtils.isEmpty(danmu) ? "" : danmu.trim();
        danmuTitle = TextUtils.isEmpty(title) ? "" : title;
        danmuEpisode = TextUtils.isEmpty(episode) ? "" : episode;
        liveMode = DanmuLoadController.isWsDanmakuUrl(danmuText);
        liveDanmakuCount = 0;
        pendingLoad = false;
        view.clearContent();
        view.setConfig(FrameConfig.fromSettings());
        boolean hasDanmu = !TextUtils.isEmpty(danmuText);
        if (listener != null) listener.setHasDanmu(hasDanmu);
        if (!hasDanmu || !DanmuHelper.isOpen()) {
            view.setVisibility(View.GONE);
            return;
        }
        if (liveMode) {
            view.setLiveMode();
            view.setVisibility(View.VISIBLE);
            return;
        }
        load(danmuText);
    }

    private void load(String danmu) {
        if (TextUtils.isEmpty(danmu)) return;
        pendingLoad = false;
        final int seq = loadSeq.incrementAndGet();
        if (executor == null || executor.isShutdown()) executor = Executors.newSingleThreadExecutor();
        LOG.i("echo-danmu(frame) load title: " + danmuTitle + ", episode: " + danmuEpisode
                + ", source: " + summary(danmu));
        final Parser.CancelChecker cancel = () -> seq != loadSeq.get();
        executor.execute(() -> {
            FrameComments data;
            int sourceCount = 0;
            try {
                String content = Parser.loadSource(danmu, cancel);
                if (cancel.isCancelled()) return;
                Danmu parsed = Danmu.fromXml(content, 0, cancel::isCancelled);
                if (cancel.isCancelled()) return;
                sourceCount = parsed.getData().size();
                data = FrameComments.build(parsed.getData(), cancel);
            } catch (Throwable th) {
                LOG.e("echo-danmu(frame) parse error: " + th.getMessage());
                data = FrameComments.empty();
            }
            if (cancel.isCancelled()) return;
            final FrameComments result = data;
            final int resultSourceCount = sourceCount;
            main.post(() -> onLoaded(seq, result, resultSourceCount));
        });
    }

    private void onLoaded(int seq, FrameComments data, int sourceCount) {
        if (seq != loadSeq.get()) return;
        lastDanmakuCount = data.size;
        LOG.i("echo-danmu(frame) parsed count: " + data.size);
        DanmuLoadController.LoadCallback callback = loadCallback;
        loadCallback = null;
        if (data.size <= 0) {
            view.setVisibility(View.GONE);
            if (callback != null) {
                if (sourceCount > 0) callback.onLoaded(0);
                else callback.onFailed();
            }
            return;
        }
        if (!DanmuHelper.isOpen()) {
            pendingLoad = true;
            return;
        }
        view.setConfig(FrameConfig.fromSettings());
        view.setComments(data);
        view.setVisibility(View.VISIBLE);
        if (callback != null) callback.onLoaded(data.size);
    }

    @Override
    public void startIfReady() {
        if (pendingLoad && !liveMode && !TextUtils.isEmpty(danmuText) && DanmuHelper.isOpen()) {
            load(danmuText);
        }
        view.notifyPlay();
    }

    // ------------------------------------------------------------------ 实时弹幕

    @Override
    public void addLiveDanmaku(String content, int mode, int color, float fontSize) {
        if (!liveMode || !DanmuHelper.isOpen()) return;
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) return;
        int type;
        switch (mode) {
            case 4: type = FrameComments.TYPE_BOTTOM; break;
            case 5: type = FrameComments.TYPE_TOP; break;
            case 6: type = FrameComments.TYPE_REVERSE; break;
            case 7: return; // 简报里没有高级弹幕的运动参数
            default: type = FrameComments.TYPE_SCROLL; break;
        }
        if (type == FrameComments.TYPE_BOTTOM && !DanmuHelper.isShowBottom()) return;
        if (type == FrameComments.TYPE_TOP && !DanmuHelper.isShowTop()) return;
        if (type == FrameComments.TYPE_SCROLL && !DanmuHelper.isShowScroll()) return;
        if (type == FrameComments.TYPE_REVERSE && !DanmuHelper.isShowReverse()) return;
        int argb = 0xFF000000 | (color == 0 ? 0xFFFFFF : (color & 0xFFFFFF));
        view.addLive(text, type, argb, fontSize > 0 ? fontSize : 25f);
        liveDanmakuCount++;
        if (view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ 设置

    @Override
    public void applySettings(boolean reload) {
        if (!DanmuHelper.isOpen()) {
            close();
            if (listener != null) listener.setHasDanmu(!TextUtils.isEmpty(danmuText));
            return;
        }
        view.setConfig(FrameConfig.fromSettings());
        if (reload && !liveMode && !TextUtils.isEmpty(danmuText)) load(danmuText);
    }

    @Override
    public void applyStyleSettings() {
        view.setConfig(FrameConfig.fromSettings());
    }

    @Override
    public void applyLiveSettings(int maxLine, float speed, float alpha, float scale, int stroke, int margin) {
        view.setConfig(FrameConfig.of(maxLine, speed, alpha, scale, stroke, margin));
    }

    // ------------------------------------------------------------------ 开关与释放

    @Override
    public boolean toggle() {
        boolean next = !DanmuHelper.isOpen();
        DanmuHelper.setOpen(next);
        if (next) {
            if (TextUtils.isEmpty(danmuText)) return true;
            view.setConfig(FrameConfig.fromSettings());
            if (liveMode) {
                view.setLiveMode();
                view.setVisibility(View.VISIBLE);
            } else {
                load(danmuText);
            }
        } else {
            close();
        }
        return next;
    }

    private void close() {
        DanmakuApi.cancel();
        loadSeq.incrementAndGet();
        pendingLoad = !TextUtils.isEmpty(danmuText) && !liveMode;
        view.clearContent();
        view.setVisibility(View.GONE);
    }

    @Override
    public void reset() {
        DanmakuApi.cancel();
        loadSeq.incrementAndGet();
        danmuText = "";
        danmuTitle = "";
        danmuEpisode = "";
        liveMode = false;
        pendingLoad = false;
        loadCallback = null;
        liveDanmakuCount = 0;
        if (listener != null) listener.setHasDanmu(false);
        view.clearContent();
        view.setVisibility(View.GONE);
    }

    @Override
    public void destroy() {
        reset();
        if (videoView != null) {
            videoView.setDanmuSeekListener(null);
            videoView.setDanmuPlaybackListener(null);
        }
        view.setPlaybackSource(null);
        view.release();
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private static String summary(String danmu) {
        if (danmu.startsWith("http") || danmu.startsWith("file")) return danmu;
        return "inline xml length=" + danmu.length();
    }
}
