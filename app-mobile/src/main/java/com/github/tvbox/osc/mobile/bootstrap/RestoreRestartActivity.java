package com.github.tvbox.osc.mobile.bootstrap;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;

import com.github.tvbox.osc.mobile.MainActivity;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class RestoreRestartActivity extends Activity {
    private static final String PROCESS_SUFFIX = ":restore_restart";
    private static final String EXTRA_PREVIOUS_PID = "previous_process_id";
    private static final String EXTRA_SKIP_SPLASH = "skip_splash_once";

    public static boolean isRestartProcess(Context context) {
        String expected = context.getPackageName() + PROCESS_SUFFIX;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return expected.equals(Application.getProcessName());
        }
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo process : processes) {
                if (process.pid == Process.myPid()) return expected.equals(process.processName);
            }
        }
        try (FileInputStream input = new FileInputStream("/proc/self/cmdline")) {
            byte[] bytes = new byte[256];
            int count = input.read(bytes);
            if (count <= 0) return false;
            int end = 0;
            while (end < count && bytes[end] != 0) end++;
            return expected.equals(new String(bytes, 0, end, StandardCharsets.UTF_8));
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }

    public static void restart(Context context) {
        restart(context, false);
    }

    public static void restart(Context context, boolean skipSplashOnce) {
        Intent intent = new Intent(context, RestoreRestartActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_PREVIOUS_PID, Process.myPid())
                .putExtra(EXTRA_SKIP_SPLASH, skipSplashOnce);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int previousPid = getIntent().getIntExtra(EXTRA_PREVIOUS_PID, -1);
        if (!isRestartProcess(this) || previousPid <= 0 || previousPid == Process.myPid()) {
            finish();
            return;
        }
        Process.killProcess(previousPid);
        Intent intent = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(EXTRA_SKIP_SPLASH, getIntent().getBooleanExtra(EXTRA_SKIP_SPLASH, false));
        startActivity(intent);
        finish();
        Process.killProcess(Process.myPid());
    }
}
