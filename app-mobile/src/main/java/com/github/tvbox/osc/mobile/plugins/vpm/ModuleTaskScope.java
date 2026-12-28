/* 所有模块共用一个惰性调度池，每个启用周期单独跟踪任务和网络订阅。 */
package com.github.tvbox.osc.mobile.plugins.vpm;

import com.fongmi.vodplus.module.ModuleTasks;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

final class ModuleTaskScope implements ModuleTasks {
    private static final class Pool {
        static final ScheduledThreadPoolExecutor INSTANCE = new ScheduledThreadPoolExecutor(3,
                action -> {
                    Thread thread = new Thread(action, "VPM-Task");
                    thread.setContextClassLoader(ModuleTaskScope.class.getClassLoader());
                    return thread;
                });
        static {
            INSTANCE.setRemoveOnCancelPolicy(true);
            INSTANCE.setKeepAliveTime(30, TimeUnit.SECONDS);
            INSTANCE.allowCoreThreadTimeOut(true);
        }
    }

    private final BooleanSupplier current;
    private final ClassLoader loader;
    private final Consumer<Throwable> report;
    private final Set<Job> jobs = new HashSet<>();
    private final Semaphore permits = new Semaphore(2);
    private volatile boolean active = true;

    ModuleTaskScope(BooleanSupplier current, ClassLoader loader, Consumer<Throwable> report) {
        this.current = current;
        this.loader = loader;
        this.report = report;
    }

    @Override public boolean isActive() { return active && current.getAsBoolean(); }

    @Override public Handle schedule(Runnable action, long delay, TimeUnit unit) {
        return submit(action, unit.toNanos(delay), 0);
    }

    @Override public Handle scheduleAtFixedRate(Runnable action, long delay, long period, TimeUnit unit) {
        if (period <= 0) throw new IllegalArgumentException("周期必须大于零");
        return submit(action, unit.toNanos(delay), unit.toNanos(period));
    }

    private synchronized Job submit(Runnable action, long delay, long period) {
        if (!isActive()) throw new RejectedExecutionException("模块已停用");
        if (jobs.size() >= 128) throw new RejectedExecutionException("模块任务过多");
        Job job = new Job(Objects.requireNonNull(action), period);
        jobs.add(job);
        job.next = System.nanoTime() + Math.max(0, delay);
        job.plan(delay);
        return job;
    }

    @Override public synchronized Handle onNetworkChanged(Consumer<Boolean> listener) {
        if (!isActive()) throw new RejectedExecutionException("模块已停用");
        Objects.requireNonNull(listener);
        if (jobs.size() >= 127) throw new RejectedExecutionException("模块订阅过多");
        Job subscription = new Job(() -> {}, 0);
        subscription.network = ModuleNetworks.listen(available -> {
            try {
                execute(() -> { if (!subscription.cancelled) listener.accept(available); });
            } catch (RejectedExecutionException ignored) {}
        });
        jobs.add(subscription);
        return subscription;
    }

    @Override public synchronized void cancelAll() {
        for (Job job : new ArrayList<>(jobs)) job.cancel();
    }

    synchronized void close() { active = false; cancelAll(); }

    private final class Job implements Handle, Runnable {
        final Runnable action;
        final long period;
        volatile boolean cancelled;
        long next;
        Handle network;
        ScheduledFuture<?> future;
        Thread executing;

        Job(Runnable action, long period) { this.action = action; this.period = period; }

        void plan(long delay) { future = Pool.INSTANCE.schedule(this, delay, TimeUnit.NANOSECONDS); }

        @Override public void run() {
            synchronized (ModuleTaskScope.this) {
                if (cancelled || !isActive()) { jobs.remove(this); return; }
                // 不占住线程等待同模块的长任务，给其它模块留出执行机会。
                if (!permits.tryAcquire()) { plan(TimeUnit.MILLISECONDS.toNanos(100)); return; }
                executing = Thread.currentThread();
            }
            ClassLoader previous = executing.getContextClassLoader();
            try {
                executing.setContextClassLoader(loader);
                if (isActive() && !cancelled) action.run();
            } catch (RuntimeException | LinkageError | AssertionError error) {
                report.accept(error);
            } finally {
                executing.setContextClassLoader(previous);
                permits.release();
                synchronized (ModuleTaskScope.this) {
                    executing = null;
                    if (period > 0 && isActive() && !cancelled) {
                        long now = System.nanoTime();
                        next += period;
                        if (next <= now) next += ((now - next) / period + 1) * period;
                        plan(next - now);
                    } else jobs.remove(this);
                }
            }
        }

        @Override public void cancel() {
            synchronized (ModuleTaskScope.this) {
                if (cancelled) return;
                cancelled = true;
                jobs.remove(this);
                if (future != null) future.cancel(executing != Thread.currentThread());
                if (network != null) network.cancel();
            }
        }
    }
}
