package com.github.tvbox.osc.mobile.ui.home.diy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.github.tvbox.osc.mobile.ui.settings.DiyPrioritySearchPanel
import com.github.tvbox.osc.mobile.ui.settings.LocalSettingsSearchLocation

/** DIY 页内部路由：主题库 → 主题设置 → 源码编辑 / 预览 / 优先级 */
sealed interface DiyRoute {
    data object Library : DiyRoute
    data class Detail(val themeId: String) : DiyRoute
    data class Editor(val themeId: String, val line: Int = 0) : DiyRoute
    data class Preview(val themeId: String) : DiyRoute
    data object Priority : DiyRoute
}

/** 页面状态的保存键：编辑器不区分跳转行号，回到同一主题的编辑器仍是原来的光标和滚动 */
private fun DiyRoute.stateKey(): String = when (this) {
    DiyRoute.Library -> "library"
    is DiyRoute.Detail -> "detail:$themeId"
    is DiyRoute.Editor -> "editor:$themeId"
    is DiyRoute.Preview -> "preview:$themeId"
    DiyRoute.Priority -> "priority"
}

@Composable
fun DiyRoot(onBack: () -> Unit) {
    val stack = remember { mutableStateListOf<DiyRoute>(DiyRoute.Library) }
    // 子页面返回时，下面那一页的滚动位置、展开状态、输入内容都要原样恢复
    val holder = rememberSaveableStateHolder()
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { RfwThemeStore.prewarm(context) }
    val push: (DiyRoute) -> Unit = { ThumbQueue.pause(320); stack.add(it) }
    val searchLocation = LocalSettingsSearchLocation.current
    LaunchedEffect(searchLocation) {
        if (searchLocation?.section == DiyPrioritySearchPanel && stack.last() == DiyRoute.Library) push(DiyRoute.Priority)
    }
    val pop: () -> Unit = {
        if (stack.size > 1) {
            ThumbQueue.pause(320)
            val popped = stack.removeAt(stack.lastIndex)
            // 出栈的页面不再保留状态；同一页在栈里还有一份时（详情→详情）保留
            if (stack.none { it.stateKey() == popped.stateKey() }) holder.removeState(popped.stateKey())
        } else onBack()
    }
    BackHandler(enabled = stack.size > 1) { pop() }

    val depth = stack.size
    AnimatedContent(
        targetState = stack.last() to depth,
        transitionSpec = {
            val forward = targetState.second >= initialState.second
            (slideInHorizontally(tween(260)) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(60))) togetherWith
                (slideOutHorizontally(tween(260)) { if (forward) -it / 8 else it / 8 } + fadeOut(tween(180)))
        },
        label = "diy",
    ) { (route, _) ->
        holder.SaveableStateProvider(route.stateKey()) {
            // 页面自带底色，转场时上一层不会透过来
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                when (route) {
                    DiyRoute.Library -> DiyLibraryPage(onBack = pop, onOpen = { push(DiyRoute.Detail(it)) }, onPriority = { push(DiyRoute.Priority) }, onEdit = { push(DiyRoute.Editor(it)) })
                    is DiyRoute.Detail -> DiyDetailPage(
                        themeId = route.themeId,
                        onBack = pop,
                        onEdit = { push(DiyRoute.Editor(it)) },
                        onPreview = { push(DiyRoute.Preview(it)) },
                        onOpenTheme = { id -> stack[stack.lastIndex] = DiyRoute.Detail(id) },
                        onDeleted = pop,
                    )
                    is DiyRoute.Editor -> DiyEditorPage(
                        themeId = route.themeId,
                        initialLine = route.line,
                        onBack = pop,
                        onSavedAs = { id ->
                            // 内置主题另存后，返回链路换成新主题
                            stack.removeAt(stack.lastIndex)
                            if (stack.lastOrNull() is DiyRoute.Detail) stack[stack.lastIndex] = DiyRoute.Detail(id)
                            stack.add(DiyRoute.Editor(id))
                        },
                    )
                    is DiyRoute.Preview -> DiyPreviewPage(themeId = route.themeId, onBack = pop, onEdit = { id, line -> push(DiyRoute.Editor(id, line)) })
                    DiyRoute.Priority -> DiyPriorityPage(onBack = pop, onOpen = { push(DiyRoute.Detail(it)) })
                }
            }
        }
    }
}
