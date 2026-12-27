package com.github.tvbox.osc.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import androidx.core.content.FileProvider;

import com.orhanobut.hawk.Hawk;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 本机诊断日志中心：崩溃日志始终自动记录，运行日志（接口 / 爬虫源解析链路）按设置页的开关记录。
 * 所有内容只落在设备本地，不会自动上传；排查问题时用户自己在「设置 → 日志与诊断」里查看或分享给源作者。
 *
 * 设计要点：
 * - 崩溃捕获不受任何开关影响，保证"崩溃了但抓不到日志"的情况不会再发生；
 * - 运行日志默认关闭，避免长期写盘；排查爬虫源问题时打开，复现后导出即可；
 * - 所有磁盘写入都在单独的后台线程队列里完成，不拖慢网络 / 解析主流程；
 * - 文件按大小与时间自动轮转、清理，不会无限增长。
 */
public final class DiagnosticLogger {

    private DiagnosticLogger() {
    }

    /** 一份日志文件，供设置页展示列表用 */
    public static final class LogFile {
        public final File file;
        public final boolean crash;

        LogFile(File file, boolean crash) {
            this.file = file;
            this.crash = crash;
        }

        public String getName() {
            return file.getName();
        }

        public long getSize() {
            return file.length();
        }

        public long getLastModified() {
            return file.lastModified();
        }
    }

    /** 悬浮日志小窗订阅实时条目用；Compose 侧包一层 Flow，核心只负责搬数据，不依赖协程 */
    public interface LiveLogListener {
        void onUpdate(List<String> recentLines);
    }

    private static final String DIR_NAME = "diagnostics";
    private static final String RUNTIME_LOG = "runtime.log";
    private static final String RUNTIME_LOG_BACKUP = "runtime.log.1";
    private static final String CRASH_PREFIX = "crash_";
    private static final String CRASH_SUFFIX = ".log";
    /** 运行日志单文件超过这个大小就轮转一份 .1 备份，总占用最多约两倍 */
    private static final long RUNTIME_LOG_MAX_BYTES = 2L * 1024 * 1024;
    /** 崩溃现场最多保留这么多份，超出的从最旧的开始删 */
    private static final int CRASH_LOG_MAX_COUNT = 20;
    /** 崩溃现场超过这个天数自动清理，避免占用户空间 */
    private static final long CRASH_LOG_MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000;

    private static volatile Context appContext;
    private static volatile File logDir;
    private static final AtomicBoolean installed = new AtomicBoolean(false);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Object liveLock = new Object();
    private static final ArrayDeque<String> liveRing = new ArrayDeque<>();
    private static final int LIVE_RING_CAP = 300;
    private static final CopyOnWriteArrayList<LiveLogListener> liveListeners = new CopyOnWriteArrayList<>();

    private static final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "diag-logger-io");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    private static final ThreadLocal<SimpleDateFormat> LINE_TIME_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault()));
    private static final ThreadLocal<SimpleDateFormat> FILE_TIME_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()));

    /**
     * 在 App.onCreate() 里尽早调用：崩溃兜底必须在其余初始化流程之前就位，
     * 否则初始化阶段本身出问题也抓不到现场。
     */
    public static void init(Context context) {
        if (!installed.compareAndSet(false, true)) return;
        appContext = context.getApplicationContext();
        logDir = resolveLogDir(appContext);
        //noinspection ResultOfMethodCallIgnored
        logDir.mkdirs();

        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                recordCrash(thread, throwable);
            } catch (Throwable ignored) {
                // 记录崩溃日志本身绝不能再引发一次崩溃
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            } else {
                Process.killProcess(Process.myPid());
                System.exit(10);
            }
        });

        ioExecutor.execute(DiagnosticLogger::purgeOldCrashLogsQuietly);
    }

    private static File resolveLogDir(Context context) {
        File external = context.getExternalFilesDir(null);
        File base = external != null ? external : context.getFilesDir();
        return new File(base, DIR_NAME);
    }

    // ---------------------------------------------------------------- 运行日志（开关控制）

    public static boolean isVerboseEnabled() {
        return Hawk.get(HawkConfig.DIAGNOSTIC_LOG_VERBOSE, false);
    }

    public static void setVerboseEnabled(boolean enabled) {
        Hawk.put(HawkConfig.DIAGNOSTIC_LOG_VERBOSE, enabled);
    }

    public static boolean isFloatingOverlayEnabled() {
        return Hawk.get(HawkConfig.DIAGNOSTIC_LOG_FLOATING_OVERLAY, false);
    }

    public static void setFloatingOverlayEnabled(boolean enabled) {
        Hawk.put(HawkConfig.DIAGNOSTIC_LOG_FLOATING_OVERLAY, enabled);
    }

    /** 注册后立即收到一次当前快照，不用等下一条新日志才看到内容 */
    public static void addLiveListener(LiveLogListener listener) {
        liveListeners.add(listener);
        List<String> snapshot;
        synchronized (liveLock) {
            snapshot = new ArrayList<>(liveRing);
        }
        listener.onUpdate(snapshot);
    }

    public static void removeLiveListener(LiveLogListener listener) {
        liveListeners.remove(listener);
    }

    private static void pushLive(String line) {
        if (liveListeners.isEmpty()) return;
        List<String> snapshot;
        synchronized (liveLock) {
            liveRing.addLast(line);
            while (liveRing.size() > LIVE_RING_CAP) liveRing.removeFirst();
            snapshot = new ArrayList<>(liveRing);
        }
        // 监听者是 Compose 状态，统一在主线程回调，省得每个订阅者各自处理线程切换
        mainHandler.post(() -> {
            for (LiveLogListener l : liveListeners) l.onUpdate(snapshot);
        });
    }

    /** LOG.trace / LOG.i / LOG.e 在开关打开时会调用这个；异步写盘，不拖主流程 */
    public static void appendRuntime(String tag, String message) {
        if (logDir == null || !isVerboseEnabled()) return;
        final String line = LINE_TIME_FORMAT.get().format(new Date())
                + (tag == null || tag.isEmpty() ? " " : " [" + tag + "] ")
                + message;
        pushLive(line);
        ioExecutor.execute(() -> writeRuntimeLine(line));
    }

    private static void writeRuntimeLine(String line) {
        try {
            File file = new File(logDir, RUNTIME_LOG);
            if (file.exists() && file.length() > RUNTIME_LOG_MAX_BYTES) {
                File backup = new File(logDir, RUNTIME_LOG_BACKUP);
                //noinspection ResultOfMethodCallIgnored
                backup.delete();
                //noinspection ResultOfMethodCallIgnored
                file.renameTo(backup);
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                writer.write(line);
                writer.write('\n');
            }
        } catch (IOException ignored) {
        }
    }

    // ---------------------------------------------------------------- 崩溃日志（始终记录，不受开关影响）

    private static void recordCrash(Thread thread, Throwable throwable) {
        if (logDir == null) return;
        //noinspection ResultOfMethodCallIgnored
        logDir.mkdirs();
        File file = new File(logDir, CRASH_PREFIX + FILE_TIME_FORMAT.get().format(new Date()) + CRASH_SUFFIX);
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8)) {
            writer.write(buildCrashReport(thread, throwable));
        } catch (IOException ignored) {
        }
        purgeOldCrashLogsQuietly();
    }

    private static String buildCrashReport(Thread thread, Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        sb.append("影视车崩溃日志\n");
        sb.append("时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(new Date())).append('\n');
        Context context = appContext;
        if (context != null) {
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                sb.append("应用版本: ").append(info.versionName).append(" (").append(versionCodeOf(info)).append(")\n");
            } catch (Exception ignored) {
            }
            sb.append("包名: ").append(context.getPackageName()).append('\n');
        }
        sb.append("设备: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("系统: Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("ABI: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        Runtime runtime = Runtime.getRuntime();
        long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        long maxMb = runtime.maxMemory() / (1024 * 1024);
        sb.append("内存: 已用 ").append(usedMb).append("MB / 上限 ").append(maxMb).append("MB\n");
        sb.append("线程: ").append(thread.getName()).append("main".equals(thread.getName()) ? "（主线程）" : "").append('\n');
        sb.append("--------------------------------\n");
        StringWriter stackWriter = new StringWriter();
        throwable.printStackTrace(new PrintWriter(stackWriter));
        sb.append(stackWriter);
        return sb.toString();
    }

    private static long versionCodeOf(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.getLongVersionCode();
        }
        //noinspection deprecation
        return info.versionCode;
    }

    private static void purgeOldCrashLogsQuietly() {
        File dir = logDir;
        if (dir == null) return;
        File[] files = dir.listFiles((d, name) -> name.startsWith(CRASH_PREFIX) && name.endsWith(CRASH_SUFFIX));
        if (files == null || files.length == 0) return;
        long cutoff = System.currentTimeMillis() - CRASH_LOG_MAX_AGE_MS;
        List<File> list = new ArrayList<>(Arrays.asList(files));
        Collections.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = 0; i < list.size(); i++) {
            File f = list.get(i);
            if (i >= CRASH_LOG_MAX_COUNT || f.lastModified() < cutoff) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    // ---------------------------------------------------------------- 查看 / 导出 / 清空（设置页用）

    public static List<LogFile> listLogFiles() {
        List<LogFile> result = new ArrayList<>();
        File dir = logDir;
        if (dir == null) return result;
        File[] files = dir.listFiles();
        if (files == null) return result;
        for (File f : files) {
            if (!f.isFile() || f.length() == 0) continue;
            result.add(new LogFile(f, f.getName().startsWith(CRASH_PREFIX)));
        }
        Collections.sort(result, (a, b) -> Long.compare(b.getLastModified(), a.getLastModified()));
        return result;
    }

    public static long totalSizeBytes() {
        long total = 0;
        for (LogFile f : listLogFiles()) total += f.getSize();
        return total;
    }

    /** 读内容用于页内预览；文件太大时只取末尾一段（最新内容通常更有用） */
    public static String readPreview(File file, int maxChars) {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long approxBytesWanted = maxChars * 4L; // UTF-8 一个字符最多占 4 字节，粗略估算
            long skip = Math.max(0, length - approxBytesWanted);
            raf.seek(skip);
            byte[] buffer = new byte[(int) (length - skip)];
            raf.readFully(buffer);
            String text = new String(buffer, StandardCharsets.UTF_8);
            if (text.length() > maxChars) {
                text = text.substring(text.length() - maxChars);
            }
            return (skip > 0 ? "……（前面内容已省略）……\n" : "") + text;
        } catch (IOException e) {
            return "读取失败：" + e.getMessage();
        }
    }

    public static void clearAll() {
        ioExecutor.execute(() -> {
            File dir = logDir;
            if (dir == null) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        });
    }

    public static void delete(LogFile logFile) {
        ioExecutor.execute(() -> {
            //noinspection ResultOfMethodCallIgnored
            logFile.file.delete();
        });
    }

    /** 把当前所有日志打包成一个 zip，放在 cacheDir 下，供分享用；没有日志时返回 null */
    public static File exportZip(Context context) {
        List<LogFile> files = listLogFiles();
        if (files.isEmpty()) return null;
        File shareDir = new File(context.getCacheDir(), "diagnostics_share");
        //noinspection ResultOfMethodCallIgnored
        shareDir.mkdirs();
        File zipFile = new File(shareDir, "Yingshiche_logs_" + FILE_TIME_FORMAT.get().format(new Date()) + ".zip");
        byte[] buffer = new byte[8192];
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (LogFile logFile : files) {
                try (FileInputStream fis = new FileInputStream(logFile.file)) {
                    zos.putNextEntry(new ZipEntry(logFile.getName()));
                    int read;
                    while ((read = fis.read(buffer)) > 0) {
                        zos.write(buffer, 0, read);
                    }
                    zos.closeEntry();
                }
            }
        } catch (IOException e) {
            return null;
        }
        return zipFile;
    }

    /** 分享单个日志 / 打包 zip；统一走 FileProvider，避免高版本 Android 的 FileUriExposedException */
    public static Intent shareIntent(Context context, File file, String subject) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(file.getName().endsWith(".zip") ? "application/zip" : "text/plain");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return Intent.createChooser(intent, "分享诊断日志");
    }
}
