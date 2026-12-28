package com.github.tvbox.osc.player.danmu;

/**
 * 逐帧弹幕时钟。播放器只提供时间采样，画面时间按 vsync 连续推算。
 * 采样误差改变目标校正率，实际速率平滑趋近目标；对这段变化直接积分，
 * 因而不会在每次采样时突然加减速，也不靠反向跳位或停帧消除普通误差。
 * 所有调用都在同一条引擎线程上执行。
 */
final class FrameClock {
    /** 超过它才视为隐式跳转，让引擎按新时间重建内容。 */
    static final double DISCONTINUITY_MS = 1500d;
    private static final double CORRECTION_LIMIT = 0.10d;
    private static final double CORRECTION_HORIZON_MS = 1800d;
    private static final double RATE_SETTLE_MS = 400d;
    private static final double DEADBAND_MS = 6d;

    private boolean initialized;
    private boolean running;
    private double anchorPos;
    private long anchorNs;
    private double speed = 1d;
    /** 相对播放倍速的微调；锚点处的实际值和采样指定的目标值。 */
    private double correction;
    private double targetCorrection;
    /** 画面上的时间只往前走，显式或足够大的隐式跳转除外。 */
    private double lastOut = Double.NaN;

    boolean isRunning() {
        return running;
    }

    double speed() {
        return speed;
    }

    /** 不带单调保护的连续时间，供采样比较；不会修改锚点。 */
    double predict(long ns) {
        if (!running) return anchorPos;
        double elapsed = (ns - anchorNs) / 1e6d;
        // 回调的 vsync 时间可能略早于刚收到的采样，沿当前速率向过去外推。
        if (elapsed <= 0d) return anchorPos + speed * elapsed * (1d + correction);
        double settled = -Math.expm1(-elapsed / RATE_SETTLE_MS);
        double corrected = targetCorrection * elapsed
                + (correction - targetCorrection) * RATE_SETTLE_MS * settled;
        return anchorPos + speed * (elapsed + corrected);
    }

    double frameTime(long frameNs) {
        double t = predict(frameNs);
        if (!Double.isNaN(lastOut) && t < lastOut) t = lastOut;
        lastOut = t;
        return t;
    }

    double lastFrameTime() {
        return Double.isNaN(lastOut) ? anchorPos : lastOut;
    }

    /** 显式拖动立即对齐，并清掉此前采样产生的校正。 */
    void seek(double pos, long ns, boolean keepRunning) {
        initialized = true;
        anchorPos = pos;
        anchorNs = ns;
        correction = targetCorrection = 0d;
        lastOut = Double.NaN;
        running = keepRunning;
    }

    void pause(long ns) {
        if (!running) return;
        anchorPos = Math.max(lastFrameTime(), predict(ns));
        anchorNs = ns;
        correction = targetCorrection = 0d;
        running = false;
    }

    void setSpeed(double value, long ns) {
        double next = value > 0.01d && !Double.isInfinite(value) ? value : 1d;
        if (next == speed) return;
        reanchor(ns);
        speed = next;
    }

    /** 把当前连续曲线移到新锚点，同时保留该时刻的实际速率。 */
    private void reanchor(long ns) {
        if (running) {
            double elapsed = (ns - anchorNs) / 1e6d;
            anchorPos = predict(ns);
            correction = targetCorrection
                    + (correction - targetCorrection) * Math.exp(-elapsed / RATE_SETTLE_MS);
        }
        anchorNs = ns;
    }

    private void correctToward(double error) {
        // 连续死区：越过边界时也不会凭空多出一档校正率。
        double outside = Math.max(0d, Math.abs(error) - DEADBAND_MS);
        double rate = outside / (CORRECTION_HORIZON_MS * speed);
        targetCorrection = Math.copySign(Math.min(CORRECTION_LIMIT, rate), error);
    }

    /**
     * @param advancing 播放器在播且播放位置确实在推进
     * @return 是否发生了需要重新排布内容的时间跳转
     */
    boolean onSample(double pos, long ns, boolean advancing, double newSpeed) {
        setSpeed(newSpeed, ns);
        if (!initialized) {
            double gap = pos - lastFrameTime();
            seek(pos, ns, advancing);
            return Math.abs(gap) > DISCONTINUITY_MS;
        }
        double predicted = predict(ns);
        double error = pos - predicted;
        if (Math.abs(error) > DISCONTINUITY_MS) {
            seek(pos, ns, advancing);
            return true;
        }
        if (!advancing) {
            if (running) {
                // 缓冲可能比通知早停：靠近真实停点，但不能倒退已经显示的画面。
                anchorPos = Math.max(lastFrameTime(), Math.min(pos, predicted));
                anchorNs = ns;
                correction = targetCorrection = 0d;
                running = false;
            }
            return false;
        }
        if (!running) {
            // Resume from a stopped clock at the latest observed media position. Reusing the
            // pre-stall anchor leaves the first resumed frame behind by the entire sample gap.
            // frameTime already clamps visible output. If buffering was detected late,
            // let the media catch up instead of carrying the overshoot into the new anchor.
            anchorPos = pos;
            anchorNs = ns;
            correction = targetCorrection = 0d;
            running = true;
            return false;
        }
        reanchor(ns);
        running = true;
        correctToward(pos - anchorPos);
        return false;
    }
}
