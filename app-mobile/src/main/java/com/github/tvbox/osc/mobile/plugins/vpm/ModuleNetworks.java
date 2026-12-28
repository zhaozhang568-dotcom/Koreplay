/* 只有存在订阅时才注册一个默认网络回调，最后一个订阅释放即注销。 */
package com.github.tvbox.osc.mobile.plugins.vpm;

import android.net.ConnectivityManager;
import android.net.Network;
import com.fongmi.vodplus.module.ModuleTasks;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

final class ModuleNetworks {
    private static final Set<Consumer<Boolean>> listeners = new LinkedHashSet<>();
    private static ConnectivityManager.NetworkCallback callback;
    private static Network last;

    static ModuleTasks.Handle listen(Consumer<Boolean> listener) {
        var manager = VpmRuntime.appContext().getSystemService(ConnectivityManager.class);
        boolean initial;
        synchronized (listeners) {
            if (callback == null) {
                var next = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) { publish(this, manager); }
                    @Override public void onLost(Network network) { publish(this, manager); }
                };
                last = manager.getActiveNetwork();
                manager.registerDefaultNetworkCallback(next);
                callback = next;
            }
            listeners.add(listener);
            initial = last != null;
        }
        listener.accept(initial);
        return () -> {
            synchronized (listeners) {
                if (!listeners.remove(listener) || !listeners.isEmpty()) return;
                var previous = callback;
                callback = null;
                last = null;
                try { manager.unregisterNetworkCallback(previous); }
                catch (IllegalArgumentException ignored) {}
            }
        };
    }

    private static void publish(ConnectivityManager.NetworkCallback sender, ConnectivityManager manager) {
        java.util.List<Consumer<Boolean>> copy;
        Network active = manager.getActiveNetwork();
        synchronized (listeners) {
            if (callback != sender || java.util.Objects.equals(last, active)) return;
            last = active;
            copy = new java.util.ArrayList<>(listeners);
        }
        for (var listener : copy) listener.accept(active != null);
    }
}
