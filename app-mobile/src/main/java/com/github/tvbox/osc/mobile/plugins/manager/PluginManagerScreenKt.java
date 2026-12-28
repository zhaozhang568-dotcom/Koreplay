package com.github.tvbox.osc.mobile.plugins.manager;

import androidx.annotation.Keep;
import androidx.compose.runtime.Composer;
import java.util.Map;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

/**
 * Binary entry for already installed UI plugins. The first published owner was an
 * abstract class with static Compose methods. Keep that actual DEX type independent
 * of how Kotlin and R8 lay out the current screen implementation.
 */
@Keep
public abstract class PluginManagerScreenKt {
    private PluginManagerScreenKt() {}

    public static void PluginManagerScreen(
            PluginManagerState state, boolean canReturn, Function0<Unit> onBack,
            Function0<Unit> onChooseFile, Function1<? super String, Unit> onDownload,
            Function0<Unit> onCancel, Function1<? super String, Unit> onRemove,
            Function0<Unit> onDismissMessage, Function0<Unit> onClose,
            Composer composer, int changed) {
        PluginManagerScreenContentKt.PluginManagerScreen(state, canReturn, onBack, onChooseFile,
                onDownload, onCancel, onRemove, onDismissMessage, onClose, composer, changed);
    }

    public static void PluginManagerScreen(
            PluginManagerState state, boolean canReturn, Function0<Unit> onBack,
            Function0<Unit> onChooseFile, Function1<? super String, Unit> onDownload,
            Function0<Unit> onCancel, Function1<? super String, Unit> onRemove,
            Function0<Unit> onDismissMessage, Function0<Unit> onClose,
            Map<String, String> availableUpdates, Function0<Unit> onOpenMarket,
            Composer composer, int changed, int changed1) {
        PluginManagerScreenContentKt.PluginManagerScreen(state, canReturn, onBack, onChooseFile,
                onDownload, onCancel, onRemove, onDismissMessage, onClose, availableUpdates,
                onOpenMarket, null, composer, changed, changed1);
    }
}
