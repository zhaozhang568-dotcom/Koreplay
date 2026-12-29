package com.github.tvbox.osc.mobile.bootstrap;

import android.content.Context;
import android.util.Log;

import com.github.tvbox.osc.mobile.BuildConfig;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * TV 首次安装（或更新后组件指纹变化）时，插件部署要几十秒。以前部署在
 * Application.attachBaseContext 同步跑完，界面出不来，只能盯着白色小启动页。
 * 现在首次部署改到后台线程：MainActivity 先全屏播启动视频，播完切白色小
 * 启动页加「系统首次启动，正在部署请稍候……」，部署完成重启进程走正常启动
 * （缓存命中很快），且重启后不再重播启动视频。非首次、手机端保持原同步路径。
 */
public final class FirstDeploy {
    public static final int NOT_NEEDED = 0;
    public static final int PENDING = 1;
    public static final int DONE = 2;
    public static final int FAILED = 3;

    private static volatile int state = NOT_NEEDED;
    private static volatile boolean decided;
    private static volatile boolean appInitSkipped;

    private FirstDeploy() {}

    public static int state() { return state; }

    public static boolean isPending() { return state == PENDING; }

    /** MobileApp 因部署未完跳过了初始化，部署完必须重启进程补走正常启动。 */
    public static void markAppInitSkipped() { appInitSkipped = true; }

    /** 部署在界面创建前就完成且初始化没跳过时走正常启动，不用出部署页也不用重启。 */
    public static boolean needsSplash() {
        return state == PENDING || state == FAILED || appInitSkipped;
    }

    private static boolean isTvPackage(Context context) {
        String name = context.getPackageName();
        return name.endsWith(".tv") || name.endsWith(".tv.debug");
    }

    private static String identity(Context context) {
        File apk = new File(context.getApplicationInfo().sourceDir);
        return apk.getAbsolutePath() + ":" + apk.length() + ":" + apk.lastModified()
                + ":" + BuildConfig.VERSION_CODE + ":" + BuildConfig.HOST_COMPONENT_VERSION;
    }

    private static File marker(Context context) {
        return new File(context.getNoBackupFilesDir(), "first-deploy-attempted");
    }

    private static boolean markerMatches(Context context) {
        try {
            File file = marker(context);
            return file.isFile()
                    && identity(context).equals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim());
        } catch (Exception unreadable) {
            return false;
        }
    }

    /** 老用户升级到带本功能的版本：内置插件戳与当前包一致且部署缓存都在，就不算首次。 */
    private static boolean alreadyDeployed(Context context) {
        try {
            File plugins = new File(context.getNoBackupFilesDir(), "plugins");
            File[] stamps = plugins.listFiles((dir, name) -> name.startsWith(".builtin-") && name.endsWith(".stamp"));
            if (stamps == null || stamps.length == 0) return false;
            boolean stampMatches = false;
            for (File stamp : stamps) {
                if (identity(context).equals(new String(Files.readAllBytes(stamp.toPath()), StandardCharsets.UTF_8).trim())) {
                    stampMatches = true;
                    break;
                }
            }
            if (!stampMatches) return false;
            File cache = new File(context.getNoBackupFilesDir(), "capabilities/plugin-v2/cache");
            File[] caches = cache.listFiles(File::isDirectory);
            if (caches == null || caches.length == 0) return false;
            for (File dir : caches) {
                if (new File(dir, "stamp").isFile()) return true;
            }
            return false;
        } catch (Exception unreadable) {
            return false;
        }
    }

    /** 只判定一次；返回 true 表示本进程走首次部署流程（后台部署 + 启动页）。 */
    public static synchronized boolean beginIfNeeded(Context context) {
        if (decided) return state == PENDING || state == DONE || state == FAILED;
        decided = true;
        if (BuildConfig.DEBUG || !isTvPackage(context)) return false;
        if (markerMatches(context)) return false;
        if (alreadyDeployed(context)) {
            markAttempted(context);
            return false;
        }
        state = PENDING;
        Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            try {
                CapabilityBootstrap.install(app);
                markAttempted(app);
                state = DONE;
                Log.i("FirstDeploy", "first deploy finished");
            } catch (Exception error) {
                // 标记已尝试：重启后走同步路径重试，仍失败就正常出启动失败页，不循环。
                markAttempted(app);
                state = FAILED;
                Log.e("FirstDeploy", "first deploy failed", error);
            } catch (LinkageError error) {
                markAttempted(app);
                state = FAILED;
                Log.e("FirstDeploy", "first deploy failed", error);
            }
        }, "first-deploy");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    public static void markAttempted(Context context) {
        try {
            File file = marker(context);
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            Files.write(file.toPath(), identity(context).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // 标记写不进只是下次再走一遍首次流程，部署缓存命中很快，不影响使用。
        }
    }
}
