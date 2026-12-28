/* 临时设置模块调用的上下文类加载器，结束后归还宿主线程状态。 */
package com.github.tvbox.osc.mobile.plugins.vpm;

import java.util.concurrent.Callable;

final class ModuleCalls {
    private ModuleCalls() {}

    /**
     * 隔离页面和模块回调的异常，确保宿主仍能收尾。
     * 回调期间把 TCCL 切到模块类加载器：模块在生命周期/页面回调里用
     * ServiceLoader、反射或资源按 TCCL 找类时，应拿到自己的加载器而非宿主的。
     */
    static boolean run(String id, String operation, Runnable callback) {
        ClassLoader loader = VpmRuntime.loaderOf(id);
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            if (loader != null) thread.setContextClassLoader(loader);
            callback.run();
            return true;
        } catch (RuntimeException | LinkageError | AssertionError error) {
            VpmRuntime.log(id, operation + "：" + error.getClass().getSimpleName());
            return false;
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    static <T> T call(ClassLoader loader, Callable<T> action) throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(loader);
            return action.call();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
