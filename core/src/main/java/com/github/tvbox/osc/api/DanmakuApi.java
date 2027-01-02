package com.github.tvbox.osc.api;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.collection.ArrayMap;

import com.github.catvod.net.OkHttp;
import com.github.tvbox.osc.bean.DanmuSearchResult;
import com.github.tvbox.osc.util.DanmuHelper;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.LOG;
import com.github.catvod.crawler.js.Trans;
import com.orhanobut.hawk.Hawk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;

public class DanmakuApi {
    private static final String TAG = DanmakuApi.class.getSimpleName();
    /** LogVar 搜索、详情和弹幕内容接口可能响应较慢，避免 20 秒过早中断。 */
    private static final long DANMAKU_TIMEOUT = TimeUnit.SECONDS.toMillis(60);
    private static final int BUILTIN_MAX_RETRY = 2;
    private static final int EPISODE_QUERY_NUMBER = 0;
    private static final int EPISODE_QUERY_EMPTY = 1;
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final AtomicInteger searchSeq = new AtomicInteger();
    private static final long LOCAL_TIMEOUT = TimeUnit.SECONDS.toMillis(15);
    private static final long LOCAL_UNAVAILABLE_TTL = TimeUnit.SECONDS.toMillis(30);
    /** 本会话内连不上的本地地址及标记时间，避免每集反复等它超时。 */
    private static final ConcurrentHashMap<String, Long> localUnavailableAt = new ConcurrentHashMap<>();

    public interface SearchCallback {
        void onFound(String url);

        /** LogVar 接口匹配到的实际剧名/集名，壳层 toast 用；旧实现可以只覆写 onFound(url)。 */
        default void onFound(String url, String animeTitle, String episodeTitle) {
            onFound(url);
        }

        default void onNotFound() {
        }
    }

    public interface SearchListCallback {
        void onSuccess(List<DanmuSearchResult> results);

        void onError(String message);
    }

    public interface SearchResultCallback {
        void onSuccess(String danmu);

        void onError(String message);
    }

    public static boolean canSearch() {
        return DanmuHelper.isOpen() && !TextUtils.isEmpty(getApiUrl());
    }

    /** 是否有用户自填的弹幕地址（影视车弹幕框或下方 LogVar 列表），不含接口自带。 */
    public static boolean hasCustomApi() {
        return !TextUtils.isEmpty(shellApiUrl()) || !TextUtils.isEmpty(listFirstApiUrl());
    }

    /** 当前实际生效的弹幕地址（与播放自动匹配同一优先级），面板展示用。 */
    public static String getDisplayApiUrl() {
        return getApiUrl();
    }

    public static void setCustomApi(String api) {
        Hawk.put(HawkConfig.DANMU_API, api);
    }

    public static void search(String name, String episode, SearchCallback callback) {
        if (callback == null) return;
        try {
            List<String> candidates = candidateApiUrls();
            if (candidates.isEmpty()) { notifyNotFound(callback, searchSeq.get()); return; }
            OkHttp.cancel(TAG);
            int seq = searchSeq.incrementAndGet();
            searchCandidate(candidates, 0, name, episode, callback, seq);
        } catch (Throwable th) {
            LOG.e("echo-danmaku search start error: " + th.getMessage());
            notifyNotFound(callback, searchSeq.get());
        }
    }

    /** 降级链：当前候选连不上/超时/空结果（onNotFound）就依次试下一个候选。 */
    private static void searchCandidate(List<String> candidates, int index, String name, String episode,
                                        SearchCallback callback, int seq) {
        if (!isCurrentSearch(seq)) return;
        if (index >= candidates.size()) {
            notifyNotFound(callback, seq);
            return;
        }
        String apiUrl = candidates.get(index);
        SearchCallback wrapped = new SearchCallback() {
            @Override
            public void onFound(String url) {
                callback.onFound(url);
            }

            @Override
            public void onFound(String url, String animeTitle, String episodeTitle) {
                callback.onFound(url, animeTitle, episodeTitle);
            }

            @Override
            public void onNotFound() {
                if (index + 1 < candidates.size()) {
                    LOG.i("echo-danmaku fallback to next source: " + (index + 1));
                    searchCandidate(candidates, index + 1, name, episode, callback, seq);
                } else {
                    callback.onNotFound();
                }
            }
        };
        try {
            if (!hasPlaceholder(apiUrl) && !isDanmakuSearchApi(apiUrl)) {
                if (isShellApiUrl(apiUrl)) {
                    searchShellLikeLogvar(apiUrl, name, episode, wrapped, seq);
                } else {
                    searchBuiltin(apiUrl, name, episode, wrapped, 0, seq);
                }
                return;
            }
            newCall(apiUrl, name, episode).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    if (!isCurrentSearch(seq)) return;
                    LOG.e("echo-danmaku search error: " + e.getMessage());
                    markLocalUnavailable(apiUrl);
                    notifyNotFound(wrapped, seq);
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    if (!isCurrentSearch(seq)) return;
                    try {
                        String body = response.body() == null ? "" : response.body().string();
                        String url = parseUrl(body);
                        if (!TextUtils.isEmpty(url) && isCurrentSearch(seq)) {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (isCurrentSearch(seq)) wrapped.onFound(url);
                                }
                            });
                        } else {
                            notifyNotFound(wrapped, seq);
                        }
                    } catch (Throwable th) {
                        LOG.e("echo-danmaku search parse error: " + th.getMessage());
                        notifyNotFound(wrapped, seq);
                    }
                }
            });
        } catch (Throwable th) {
            LOG.e("echo-danmaku search candidate error: " + th.getMessage());
            markLocalUnavailable(apiUrl);
            notifyNotFound(wrapped, seq);
        }
    }

    public static void searchList(String name, String episode, SearchListCallback callback) {
        if (callback == null) return;
        OkHttp.cancel(TAG);
        int seq = searchSeq.incrementAndGet();
        List<String> candidates = candidateApiUrls();
        if (candidates.isEmpty()) {
            notifySearchListError(callback, seq, "弹幕搜索接口为空");
            return;
        }
        searchListCandidate(candidates, 0, name, episode, callback, seq);
    }

    private static void searchListCandidate(List<String> candidates, int index, String name, String episode,
                                            SearchListCallback callback, int seq) {
        if (!isCurrentSearch(seq)) return;
        if (index >= candidates.size()) {
            notifySearchListError(callback, seq, "未找到相关结果");
            return;
        }
        String apiUrl = candidates.get(index);
        SearchListCallback wrapped = new SearchListCallback() {
            @Override
            public void onSuccess(List<DanmuSearchResult> results) {
                if ((results == null || results.isEmpty()) && index + 1 < candidates.size()) {
                    searchListCandidate(candidates, index + 1, name, episode, callback, seq);
                } else {
                    callback.onSuccess(results);
                }
            }

            @Override
            public void onError(String message) {
                markLocalUnavailable(apiUrl);
                if (index + 1 < candidates.size()) {
                    searchListCandidate(candidates, index + 1, name, episode, callback, seq);
                } else {
                    callback.onError(message);
                }
            }
        };
        if (!hasPlaceholder(apiUrl) && !isDanmakuSearchApi(apiUrl)) {
            searchBuiltinList(apiUrl, name, wrapped, seq);
            return;
        }
        try {
            newCall(apiUrl, name, episode).enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    notifySearchListError(wrapped, seq, getErrorMessage(e));
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try {
                        if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                        String body = response.body() == null ? "" : response.body().string();
                        notifySearchListSuccess(wrapped, seq, parseSearchList(body));
                    } catch (Throwable th) {
                        notifySearchListError(wrapped, seq, getErrorMessage(th));
                    } finally {
                        response.close();
                    }
                }
            });
        } catch (Throwable th) {
            notifySearchListError(wrapped, seq, getErrorMessage(th));
        }
    }

    public static void loadSearchResult(DanmuSearchResult result, SearchResultCallback callback) {
        if (callback == null) return;
        OkHttp.cancel(TAG);
        int seq = searchSeq.incrementAndGet();
        if (result == null || TextUtils.isEmpty(result.getUrl())) {
            notifySearchResultError(callback, seq, "弹幕地址为空");
            return;
        }
        if (!result.isBuiltIn()) {
            notifySearchResultSuccess(callback, seq, result.getUrl());
            return;
        }
        OkHttp.newCall(OkHttp.client(timeoutFor(result.getUrl())), result.getUrl(), TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                notifySearchResultError(callback, seq, getErrorMessage(e));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try {
                    if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                    String body = response.body() == null ? "" : response.body().string();
                    String danmu = commentJsonToXml(body);
                    if (TextUtils.isEmpty(danmu)) throw new IOException("未获取到弹幕内容");
                    notifySearchResultSuccess(callback, seq, danmu);
                } catch (Throwable th) {
                    notifySearchResultError(callback, seq, getErrorMessage(th));
                } finally {
                    response.close();
                }
            }
        });
    }

    public static void cancel() {
        searchSeq.incrementAndGet();
        OkHttp.cancel(TAG);
    }

    /**
     * 下方 LogVar 列表第一个（或旧版单地址）的根地址，供列表旧数据迁移；
     * 影视车弹幕框与接口自带都不算列表成员，占位符/搜索型返回空。
     */
    public static String getCustomDanmakuBaseUrl() {
        String url = listFirstApiUrl();
        if (TextUtils.isEmpty(url) || hasPlaceholder(url) || isDanmakuSearchApi(url)) return "";
        return normalizeBaseUrl(url);
    }

    /** 同步 GET，返回响应体；失败抛 IOException，由调用方在 IO 线程处理 */
    public static String httpGetString(String url) throws IOException {
        Call call = OkHttp.newCall(OkHttp.client(timeoutFor(url)), url, TAG);
        Response response = call.execute();
        try {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            return response.body() == null ? "" : response.body().string();
        } finally {
            response.close();
        }
    }


    private static boolean isShellApiUrl(String apiUrl) {
        String shell = shellApiUrl();
        return !TextUtils.isEmpty(shell) && normalizeBaseUrl(shell).equals(normalizeBaseUrl(apiUrl));
    }

    /**
     * 影视车弹幕框与下方 LogVar 手动搜索同逻辑：先 /api/v2/search/anime
     * 再 /api/v2/bangumi/{id} 选集，最后 comment xml。自建服务对
     * search/episodes 聚合慢、本地短超时易误判未搜到；此路没结果再回落
     * search/episodes，最后才试降级链下一处。
     */
    private static void searchShellLikeLogvar(String apiUrl, String name, String episode,
                                              SearchCallback wrapped, int seq) {
        SearchCallback fallback = new SearchCallback() {
            @Override public void onFound(String url) { wrapped.onFound(url); }
            @Override public void onFound(String url, String a, String e) { wrapped.onFound(url, a, e); }
            @Override public void onNotFound() {
                if (isCurrentSearch(seq)) searchBuiltin(apiUrl, name, episode, wrapped, 0, seq);
            }
        };
        searchBuiltinAnime(normalizeBaseUrl(apiUrl), Trans.t2s(name == null ? "" : name),
                Trans.t2s(episode == null ? "" : episode), fallback, seq, true);
    }

    private static void searchBuiltinList(String apiUrl, String name, SearchListCallback callback, int seq) {
        String baseUrl = normalizeBaseUrl(apiUrl);
        String searchUrl = baseUrl + "/api/v2/search/episodes?anime=" + encode(Trans.t2s(name == null ? "" : name));
        OkHttp.newCall(OkHttp.client(timeoutFor(searchUrl)), searchUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                notifySearchListError(callback, seq, getErrorMessage(e));
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try {
                    if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
                    String body = response.body() == null ? "" : response.body().string();
                    notifySearchListSuccess(callback, seq, parseBuiltinSearchList(body, baseUrl));
                } catch (Throwable th) {
                    notifySearchListError(callback, seq, getErrorMessage(th));
                } finally {
                    response.close();
                }
            }
        });
    }

    private static void searchBuiltin(String apiUrl, String name, String episode, SearchCallback callback, int retry, int seq) {
        searchBuiltin(apiUrl, name, episode, callback, retry, seq, EPISODE_QUERY_NUMBER);
    }

    private static void searchBuiltin(String apiUrl, String name, String episode, SearchCallback callback, int retry, int seq, int queryMode) {
        final String baseUrl = normalizeBaseUrl(apiUrl);
        final String simpleName = Trans.t2s(name == null ? "" : name);
        final String simpleEpisode = Trans.t2s(episode == null ? "" : episode);
        final String episodeQuery = getEpisodeQuery(simpleEpisode, queryMode);
        final String searchUrl = baseUrl + "/api/v2/search/episodes?anime=" + encode(simpleName)
                + (TextUtils.isEmpty(episodeQuery) ? "" : "&episode=" + encode(episodeQuery));
//        LOG.i("echo-danmaku builtin search episodes: " + searchUrl + ", retry=" + retry + ", mode=" + queryMode);
        OkHttp.newCall(OkHttp.client(timeoutFor(searchUrl)), searchUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(seq)) return;
                if (retry < BUILTIN_MAX_RETRY) {
                    LOG.e("echo-danmaku builtin search error: " + e.getMessage() + ", retry later");
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (isCurrentSearch(seq)) searchBuiltin(apiUrl, name, episode, callback, retry + 1, seq, queryMode);
                        }
                    }, 1500L * (retry + 1));
                } else {
                    LOG.e("echo-danmaku builtin search error: " + e.getMessage());
                    markLocalUnavailable(apiUrl);
                    searchBuiltinAnime(baseUrl, simpleName, simpleEpisode, callback, seq, true);
                }
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(seq)) return;
                try {
                    if (!response.isSuccessful()) {
                        // 限流/服务端错误：退避重试，别把错误页当空结果放弃自动匹配
                        if ((response.code() == 429 || response.code() >= 500) && retry < BUILTIN_MAX_RETRY) {
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (isCurrentSearch(seq)) searchBuiltin(apiUrl, name, episode, callback, retry + 1, seq, queryMode);
                                }
                            }, 1500L * (retry + 1));
                        } else {
                            searchBuiltinAnime(baseUrl, simpleName, simpleEpisode, callback, seq, true);
                        }
                        return;
                    }
                    String body = response.body() == null ? "" : response.body().string();
                    EpisodeMatch episodeMatch = findEpisodeFromSearchEpisodes(body, simpleName, simpleEpisode);
                    if (episodeMatch != null && !TextUtils.isEmpty(episodeMatch.id)) {
                        loadBuiltinComment(baseUrl, simpleName, simpleEpisode, episodeMatch, callback, seq);
                        return;
                    }
                    if (isSearchEpisodesMovieResult(body)) {
                        LOG.i("echo-danmaku builtin movie result not matched, skip anime fallback");
                        notifyNotFound(callback, seq);
                        return;
                    }
                    if (tryNextEpisodeQuery(apiUrl, name, episode, callback, seq, queryMode)) return;
                    LOG.i("echo-danmaku builtin episode not matched, title: " + safeLog(simpleName) + ", episode: " + safeLog(simpleEpisode));
                    searchBuiltinAnime(baseUrl, simpleName, simpleEpisode, callback, seq, true);
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin episode parse error: " + th.getMessage());
                    if (tryNextEpisodeQuery(apiUrl, name, episode, callback, seq, queryMode)) return;
                    searchBuiltinAnime(baseUrl, simpleName, simpleEpisode, callback, seq, true);
                }
            }
        });
    }

    private static boolean tryNextEpisodeQuery(String apiUrl, String name, String episode, SearchCallback callback, int seq, int queryMode) {
        int nextMode = getNextEpisodeQueryMode(Trans.t2s(episode == null ? "" : episode), queryMode);
        if (nextMode < 0) return false;
//        LOG.i("echo-danmaku builtin retry episodes query mode: " + queryMode + " -> " + nextMode);
        searchBuiltin(apiUrl, name, episode, callback, 0, seq, nextMode);
        return true;
    }

    private static void searchBuiltinAnime(String baseUrl, String name, String episode, SearchCallback callback, int seq, boolean notifyOnEmpty) {
        final String searchUrl = baseUrl + "/api/v2/search/anime?keyword=" + encode(name);
        LOG.i("echo-danmaku builtin search anime: " + searchUrl);
        OkHttp.newCall(OkHttp.client(timeoutFor(searchUrl)), searchUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(seq)) return;
                LOG.e("echo-danmaku builtin anime error: " + e.getMessage());
                markLocalUnavailable(baseUrl);
                if (notifyOnEmpty) notifyNotFound(callback, seq);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    String animeId = findAnimeId(body, name);
                    if (TextUtils.isEmpty(animeId)) {
                        if (notifyOnEmpty) notifyNotFound(callback, seq);
                        return;
                    }
                    loadBuiltinBangumi(baseUrl, animeId, name, episode, callback, seq);
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin anime parse error: " + th.getMessage());
                    if (notifyOnEmpty) notifyNotFound(callback, seq);
                }
            }
        });
    }

    private static void loadBuiltinBangumi(String baseUrl, String animeId, String title, String episode, SearchCallback callback, int seq) {
        final String bangumiUrl = baseUrl + "/api/v2/bangumi/" + animeId;
//        LOG.i("echo-danmaku builtin bangumi: " + bangumiUrl);
        OkHttp.newCall(OkHttp.client(timeoutFor(bangumiUrl)), bangumiUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(seq)) return;
                LOG.e("echo-danmaku builtin bangumi error: " + e.getMessage());
                markLocalUnavailable(baseUrl);
                notifyNotFound(callback, seq);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    EpisodeMatch episodeMatch = findEpisode(body, episode);
                    if (episodeMatch != null && !TextUtils.isEmpty(episodeMatch.id)) {
                        loadBuiltinComment(baseUrl, title, episode, episodeMatch, callback, seq);
                    } else {
//                        LOG.i("echo-danmaku builtin bangumi episode not matched, episode: " + safeLog(episode));
                        notifyNotFound(callback, seq);
                    }
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin bangumi parse error: " + th.getMessage());
                    notifyNotFound(callback, seq);
                }
            }
        });
    }

    private static void loadBuiltinComment(String baseUrl, String title, String episode, EpisodeMatch episodeMatch, SearchCallback callback, int seq) {
        final String commentUrl = baseUrl + "/api/v2/comment/" + episodeMatch.id + "?format=xml";
        LOG.i("echo-danmaku builtin load title: " + safeLog(title)
                + ", request episode: " + safeLog(episode)
                + ", matched episode: " + safeLog(episodeMatch.title)
                + ", matched number: " + episodeMatch.number
                + ", episodeId: " + episodeMatch.id);
        LOG.i("echo-danmaku builtin comment: " + commentUrl);
        OkHttp.newCall(OkHttp.client(timeoutFor(commentUrl)), commentUrl, TAG).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                if (!isCurrentSearch(seq)) return;
                LOG.e("echo-danmaku builtin comment error: " + e.getMessage());
                markLocalUnavailable(baseUrl);
                notifyNotFound(callback, seq);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                if (!isCurrentSearch(seq)) return;
                try {
                    String body = response.body() == null ? "" : response.body().string();
                    final String xml = body != null && body.contains("<d") ? body : commentJsonToXml(body);
                    if (TextUtils.isEmpty(xml) || !isCurrentSearch(seq)) {
                        notifyNotFound(callback, seq);
                        return;
                    }
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isCurrentSearch(seq)) callback.onFound(xml, title, episodeMatch.title);
                        }
                    });
                } catch (Throwable th) {
                    LOG.e("echo-danmaku builtin comment parse error: " + th.getMessage());
                    notifyNotFound(callback, seq);
                }
            }
        });
    }

    private static void notifyNotFound(SearchCallback callback, int seq) {
        if (callback == null || !isCurrentSearch(seq)) return;
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onNotFound();
            }
        });
    }

    private static boolean isCurrentSearch(int seq) {
        return seq == searchSeq.get();
    }

    private static Call newCall(String apiUrl, String name, String episode) {
        name = Trans.t2s(name == null ? "" : name);
        episode = Trans.t2s(episode == null ? "" : episode);
        if (hasPlaceholder(apiUrl)) {
            return OkHttp.newCall(apiUrl.replace("{name}", name).replace("{episode}", episode), TAG);
        }
        ArrayMap<String, String> params = new ArrayMap<>();
        params.put("name", name);
        params.put("episode", episode);
        return OkHttp.newCall(apiUrl, OkHttp.toBody(params), TAG);
    }

    /**
     * 弹幕降级链（播放自动匹配与手动搜索一致）：
     * 1) 下方 LogVar 列表第一个（实测秒加载，优先走 LogVar 通道）；
     * 2) 壳子弹幕框（danmaku_shell_base）填的地址，不预置、没填就是空；
     * 3) 接口自带弹幕地址（ApiConfig.getDanmaku()）。
     * 前一处连不上/超时/空结果依次试下一处。
     */
    private static String getApiUrl() {
        List<String> candidates = candidateApiUrls();
        return candidates.isEmpty() ? "" : candidates.get(0);
    }

    private static List<String> candidateApiUrls() {
        List<String> candidates = new ArrayList<>();
        addCandidate(candidates, listFirstApiUrl());
        addCandidate(candidates, shellApiUrl());
        addCandidate(candidates, ApiConfig.get().getDanmaku());
        // 本会话刚连不上的本地地址先跳过，避免每集反复等超时；全被跳过时仍保留原链试一次
        List<String> available = new ArrayList<>();
        for (String candidate : candidates) {
            if (!isLocalUnavailable(candidate)) available.add(candidate);
        }
        return available.isEmpty() ? candidates : available;
    }

    private static void addCandidate(List<String> candidates, String url) {
        String value = url == null ? "" : url.trim();
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (!TextUtils.isEmpty(value) && !candidates.contains(value)) candidates.add(value);
    }

    private static String shellApiUrl() {
        // 不预置地址：没填就是空，降级链走接口自带/LogVar；已填的不覆盖
        String shell = Hawk.get("danmaku_shell_base", null);
        return shell == null ? "" : shell.trim();
    }

    public static boolean isLocalUrl(String url) {
        String value = url == null ? "" : url.trim().toLowerCase();
        return value.startsWith("http://127.0.0.1") || value.startsWith("https://127.0.0.1")
                || value.startsWith("http://localhost") || value.startsWith("https://localhost");
    }

    private static long timeoutFor(String url) {
        return isLocalUrl(url) ? LOCAL_TIMEOUT : DANMAKU_TIMEOUT;
    }

    private static void markLocalUnavailable(String url) {
        if (isLocalUrl(url)) localUnavailableAt.put(normalizeBaseUrl(url), System.currentTimeMillis());
    }

    private static boolean isLocalUnavailable(String url) {
        if (!isLocalUrl(url)) return false;
        Long at = localUnavailableAt.get(normalizeBaseUrl(url));
        return at != null && System.currentTimeMillis() - at < LOCAL_UNAVAILABLE_TTL;
    }

    /** 用户改了弹幕地址（手动填/扫码推送）后清掉不可用标记，立即按新地址试。 */
    public static void clearLocalUnavailable() {
        localUnavailableAt.clear();
    }

    /**
     * 下方 LogVar 列表（mobile_logvar_sources）第一个地址。
     * 列表从未保存过时退回旧版单地址 DANMU_API，但与影视车框/接口自带相同的
     * 只是旧版同步镜像，不算列表成员，避免接口换了还用旧地址。
     */
    private static String listFirstApiUrl() {
        String raw = Hawk.get("mobile_logvar_sources", null);
        if (raw != null) {
            try {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    String url = item == null ? "" : item.optString("url", "").trim();
                    if (!TextUtils.isEmpty(url)) return url;
                }
            } catch (Throwable ignored) {
            }
            return "";
        }
        String legacy = Hawk.get(HawkConfig.DANMU_API, "");
        legacy = legacy == null ? "" : legacy.trim();
        if (TextUtils.isEmpty(legacy)) return "";
        if (legacy.equals(shellApiUrl())) return "";
        if (legacy.equals(ApiConfig.get().getDanmaku().trim())) return "";
        return legacy;
    }

    private static boolean hasPlaceholder(String apiUrl) {
        return !TextUtils.isEmpty(apiUrl) && (apiUrl.contains("{name}") || apiUrl.contains("{episode}"));
    }

    private static boolean isDanmakuSearchApi(String apiUrl) {
        String url = apiUrl == null ? "" : apiUrl.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url.endsWith("/danmaku");
    }

    private static String normalizeBaseUrl(String apiUrl) {
        String url = apiUrl == null ? "" : apiUrl.trim();
        if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.endsWith("/87654321")) url = url.substring(0, url.length() - "/87654321".length());
        return url;
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text == null ? "" : text, "UTF-8");
        } catch (Throwable th) {
            return text == null ? "" : text;
        }
    }

    private static String getEpisodeQuery(String episode, int queryMode) {
        if (queryMode == EPISODE_QUERY_EMPTY) return "";
        int number = extractNumber(episode);
        return number > 0 ? String.valueOf(number) : "";
    }

    private static int getNextEpisodeQueryMode(String episode, int queryMode) {
        if (queryMode == EPISODE_QUERY_NUMBER && !TextUtils.isEmpty(getEpisodeQuery(episode, EPISODE_QUERY_NUMBER))) {
            return EPISODE_QUERY_EMPTY;
        }
        return -1;
    }

    private static String findAnimeId(String body, String name) throws Exception {
        JSONObject object = new JSONObject(body);
        JSONArray array = object.optJSONArray("animes");
        if (array == null) array = object.optJSONArray("anime");
        if (array == null) array = object.optJSONArray("data");
        if (array == null || array.length() <= 0) return "";
        JSONObject best = null;
        int bestScore = -1;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            int score = titleScore(name, firstString(item, "animeTitle", "title", "name"));
            if (score > bestScore) { bestScore = score; best = item; }
        }
        if (best == null) return "";
        String id = best.optString("animeId", "");
        if (TextUtils.isEmpty(id)) id = best.optString("id", "");
        return id;
    }

    /** 标题归一后打分：完全一致最高，互为包含次之，避免自动匹配拿搜索第一个结果乱配。 */
    private static int titleScore(String wanted, String candidate) {
        String a = normalizeTitle(wanted);
        String b = normalizeTitle(candidate);
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 100;
        if (b.startsWith(a) || a.startsWith(b)) return 80;
        if (b.contains(a) || a.contains(b)) return 60;
        int common = 0;
        for (int i = 0; i < a.length(); i++) if (b.indexOf(a.charAt(i)) >= 0) common++;
        return common * 40 / Math.max(a.length(), 1);
    }

    private static String normalizeTitle(String text) {
        if (text == null) return "";
        return text.replaceAll("【[^】]*】", "")
                .replaceAll("\\[[^\\]]*\\]", "")
                .replaceAll("[\\s·・:：\\-—_《》<>\"'“”‘’()（）]", "")
                .toLowerCase();
    }

    private static EpisodeMatch findEpisode(String body, String episode) throws Exception {
        return findEpisode(body, "", episode, true);
    }

    private static EpisodeMatch findEpisode(String body, String name, String episode, boolean allowMovieFallback) throws Exception {
        JSONObject object = new JSONObject(body);
        EpisodeList episodeList = findEpisodeList(object, name);
        JSONArray episodes = episodeList == null ? null : episodeList.episodes;
        if (episodes == null || episodes.length() <= 0) return null;
        int targetNumber = extractNumber(episode);
        EpisodeMatch first = null;
        EpisodeMatch firstMandarin = null;
        for (int i = 0; i < episodes.length(); i++) {
            JSONObject item = episodes.optJSONObject(i);
            if (item == null) continue;
            String id = firstString(item, "episodeId", "id");
            if (TextUtils.isEmpty(id)) continue;
            String title = firstString(item, "episodeTitle", "title", "name");
            int number = parseEpisodeNumber(firstString(item, "episodeNumber", "number", "sort"));
            EpisodeMatch match = new EpisodeMatch(id, title, number);
            if (first == null) first = match;
            if (firstMandarin == null && isMandarinTitle(title)) firstMandarin = match;
            if (!TextUtils.isEmpty(episode) && !TextUtils.isEmpty(title) && title.contains(episode)) {
                return match;
            }
            if (targetNumber > 0 && number == targetNumber) return match;
            if (targetNumber > 0 && extractNumber(title) == targetNumber) return match;
        }
        if (TextUtils.isEmpty(episode)) return first;
        if (allowMovieFallback && episodeList.isMovie) return firstMandarin == null ? first : firstMandarin;
        return null;
    }

    private static EpisodeMatch findEpisodeFromSearchEpisodes(String body, String name, String episode) throws Exception {
        EpisodeMatch match = findEpisode(body, name, episode, false);
        if (match != null) return match;
        EpisodeMatch movieFallback = findMovieFallback(new JSONObject(body), episode);
        if (movieFallback != null) {
            LOG.i("echo-danmaku episodes movie fallback episode: " + safeLog(movieFallback.title) + ", episodeId: " + movieFallback.id);
        }
        return movieFallback;
    }

    private static JSONArray findEpisodes(JSONObject object) {
        EpisodeList episodeList = findEpisodeList(object);
        return episodeList == null ? null : episodeList.episodes;
    }

    private static EpisodeList findEpisodeList(JSONObject object) {
        return findEpisodeList(object, "");
    }

    private static EpisodeList findEpisodeList(JSONObject object, String name) {
        JSONArray array = object.optJSONArray("episodes");
        if (array != null) return new EpisodeList(array, isMovieType(object));
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null) {
            array = bangumi.optJSONArray("episodes");
            if (array != null) return new EpisodeList(array, isMovieType(bangumi));
        }
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes != null) {
            JSONObject best = null;
            int bestScore = -1;
            for (int i = 0; i < animes.length(); i++) {
                JSONObject item = animes.optJSONObject(i);
                if (item == null) continue;
                array = item.optJSONArray("episodes");
                if (array == null || array.length() == 0) continue;
                int score = titleScore(name, firstString(item, "animeTitle", "title", "name"));
                if (score > bestScore) { bestScore = score; best = item; }
            }
            if (best != null) return new EpisodeList(best.optJSONArray("episodes"), isMovieType(best));
        }
        return null;
    }

    private static boolean isMovieType(JSONObject object) {
        if (object == null) return false;
        if (isMovieTypeText(object.optString("type", ""))) return true;
        if (isMovieTypeText(object.optString("typeDescription", ""))) return true;
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null && isMovieTypeText(bangumi.optString("type", ""))) return true;
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes == null) return false;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject item = animes.optJSONObject(i);
            if (item != null && isMovieTypeText(item.optString("type", ""))) return true;
        }
        return false;
    }

    private static boolean isMovieTypeText(String type) {
        return "\u7535\u5f71".equals(type);
    }

    private static boolean isMandarinTitle(String title) {
        return !TextUtils.isEmpty(title) && (title.contains("\u56fd\u8bed") || title.contains("\u666e\u901a\u8bdd"));
    }

    private static boolean isCantoneseTitle(String title) {
        return !TextUtils.isEmpty(title) && title.contains("\u7ca4\u8bed");
    }

    private static boolean prefersCantonese(String episode) {
        return isCantoneseTitle(episode);
    }

    private static boolean isPreferredLanguageTitle(String title, boolean preferCantonese) {
        return preferCantonese ? isCantoneseTitle(title) : isMandarinTitle(title);
    }

    private static boolean isSearchEpisodesMovieResult(String body) {
        try {
            JSONObject object = new JSONObject(body);
            JSONArray animes = object.optJSONArray("animes");
            if (animes == null) animes = object.optJSONArray("anime");
            if (animes == null) animes = object.optJSONArray("data");
            if (animes == null) return false;
            for (int i = 0; i < animes.length(); i++) {
                JSONObject anime = animes.optJSONObject(i);
                if (anime != null && isMovieType(anime) && anime.optJSONArray("episodes") != null) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static EpisodeMatch findMovieFallback(JSONObject object, String episode) {
        JSONArray animes = object.optJSONArray("animes");
        if (animes == null) animes = object.optJSONArray("anime");
        if (animes == null) animes = object.optJSONArray("data");
        if (animes == null) return null;
        boolean preferCantonese = prefersCantonese(episode);
        EpisodeMatch firstMovie = null;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject anime = animes.optJSONObject(i);
            if (anime == null || !isMovieType(anime)) continue;
            JSONArray episodes = anime.optJSONArray("episodes");
            if (episodes == null) continue;
            for (int j = 0; j < episodes.length(); j++) {
                JSONObject item = episodes.optJSONObject(j);
                if (item == null) continue;
                String id = firstString(item, "episodeId", "id");
                if (TextUtils.isEmpty(id)) continue;
                String title = firstString(item, "episodeTitle", "title", "name");
                EpisodeMatch match = new EpisodeMatch(id, title, parseEpisodeNumber(firstString(item, "episodeNumber", "number", "sort")));
                if (firstMovie == null) firstMovie = match;
                if (isPreferredLanguageTitle(title, preferCantonese)) return match;
            }
        }
        return firstMovie;
    }

    private static int parseEpisodeNumber(String value) {
        try {
            if (TextUtils.isEmpty(value)) return -1;
            return (int) Float.parseFloat(value);
        } catch (Throwable th) {
            return extractNumber(value);
        }
    }

    private static int extractNumber(String text) {
        if (TextUtils.isEmpty(text)) return -1;
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isDigit(ch)) builder.append(ch);
        }
        if (builder.length() == 0) return -1;
        try {
            return Integer.parseInt(builder.toString());
        } catch (Throwable th) {
            return -1;
        }
    }

    private static String commentJsonToXml(String body) throws Exception {
        JSONObject object = new JSONObject(body);
        JSONArray comments = object.optJSONArray("comments");
        if (comments == null) comments = object.optJSONArray("data");
        if (comments == null || comments.length() <= 0) return "";
        StringBuilder builder = new StringBuilder();
        builder.append("<i>");
        for (int i = 0; i < comments.length(); i++) {
            JSONObject item = comments.optJSONObject(i);
            if (item == null) continue;
            String param = item.optString("p", "");
            String text = item.optString("m", "");
            if (TextUtils.isEmpty(text)) text = item.optString("text", "");
            if (TextUtils.isEmpty(param) || TextUtils.isEmpty(text)) continue;
            builder.append("<d p=\"").append(escapeXml(normalizeDanmakuParam(param))).append("\">")
                    .append(escapeXml(text)).append("</d>");
        }
        builder.append("</i>");
        String xml = builder.toString();
        LOG.i("echo-danmaku builtin xml length: " + xml.length());
        return xml;
    }

    private static String normalizeDanmakuParam(String param) {
        String[] values = param.split(",");
        if (values.length < 4) return param;
        String time = values[0];
        String type = values[1];
        String size = values[2];
        String color = values[3];
        if (isColorValue(size)) {
            color = size;
            size = "25";
        } else if (!isColorValue(color)) {
            color = "16777215";
        }
        return time + "," + type + "," + size + "," + normalizeColor(color);
    }

    private static boolean isColorValue(String value) {
        try {
            if (TextUtils.isEmpty(value)) return false;
            String text = value.trim();
            if (text.startsWith("#")) return true;
            if (text.startsWith("0x") || text.startsWith("0X")) return true;
            long color = Long.parseLong(text);
            return color >= 0 && color <= 0x00ffffffL;
        } catch (Throwable th) {
            return false;
        }
    }

    private static String normalizeColor(String color) {
        if (TextUtils.isEmpty(color)) return "16777215";
        String text = color.trim();
        try {
            if (text.startsWith("#")) return String.valueOf(Long.parseLong(text.substring(1), 16));
            if (text.startsWith("0x") || text.startsWith("0X")) return String.valueOf(Long.parseLong(text.substring(2), 16));
        } catch (Throwable ignored) {
        }
        return text;
    }

    private static String firstString(JSONObject object, String... keys) {
        for (String key : keys) {
            String value = object.optString(key, "");
            if (!TextUtils.isEmpty(value)) return value;
        }
        return "";
    }

    private static String safeLog(String text) {
        return TextUtils.isEmpty(text) ? "" : text;
    }

    private static List<DanmuSearchResult> parseSearchList(String body) throws Exception {
        List<DanmuSearchResult> results = new ArrayList<>();
        if (TextUtils.isEmpty(body)) return results;
        String text = body.trim();
        if (text.startsWith("[")) {
            appendSearchResults(results, new JSONArray(text));
            return results;
        }
        if (!text.startsWith("{")) return results;
        JSONObject object = new JSONObject(text);
        JSONArray items = object.optJSONArray("data");
        if (items == null) items = object.optJSONArray("list");
        if (items == null) items = object.optJSONArray("results");
        if (items != null) {
            appendSearchResults(results, items);
            return results;
        }
        String url = object.optString("url", "").trim();
        if (!TextUtils.isEmpty(url)) {
            results.add(new DanmuSearchResult(firstString(object, "name", "title"), url, false));
        }
        return results;
    }

    private static void appendSearchResults(List<DanmuSearchResult> results, JSONArray items) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String url = item.optString("url", "").trim();
            if (TextUtils.isEmpty(url)) continue;
            String name = firstString(item, "name", "title", "episode", "vod_name");
            results.add(new DanmuSearchResult(name, url, false));
        }
    }

    private static List<DanmuSearchResult> parseBuiltinSearchList(String body, String baseUrl) throws Exception {
        List<DanmuSearchResult> results = new ArrayList<>();
        JSONObject object = new JSONObject(body);
        appendBuiltinResults(results, baseUrl, object, "");
        JSONObject bangumi = object.optJSONObject("bangumi");
        if (bangumi != null) appendBuiltinResults(results, baseUrl, bangumi, firstString(bangumi, "animeTitle", "title", "name"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("animes"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("anime"));
        appendBuiltinAnimeResults(results, baseUrl, object.optJSONArray("data"));
        return results;
    }

    private static void appendBuiltinAnimeResults(List<DanmuSearchResult> results, String baseUrl, JSONArray animes) {
        if (animes == null) return;
        for (int i = 0; i < animes.length(); i++) {
            JSONObject anime = animes.optJSONObject(i);
            if (anime == null) continue;
            appendBuiltinResults(results, baseUrl, anime, firstString(anime, "animeTitle", "title", "name"));
            JSONObject bangumi = anime.optJSONObject("bangumi");
            if (bangumi != null) {
                appendBuiltinResults(results, baseUrl, bangumi, firstString(anime, "animeTitle", "title", "name"));
            }
        }
    }

    private static void appendBuiltinResults(List<DanmuSearchResult> results, String baseUrl, JSONObject object, String animeName) {
        JSONArray episodes = object.optJSONArray("episodes");
        if (episodes == null) return;
        for (int i = 0; i < episodes.length(); i++) {
            JSONObject episode = episodes.optJSONObject(i);
            if (episode == null) continue;
            String id = firstString(episode, "episodeId", "id");
            if (TextUtils.isEmpty(id)) continue;
            String episodeName = firstString(episode, "episodeTitle", "title", "name");
            String name = TextUtils.isEmpty(animeName) ? episodeName : animeName + " " + episodeName;
            if (TextUtils.isEmpty(name)) name = id;
            String url = baseUrl + "/api/v2/comment/" + id + "?format=json";
            results.add(new DanmuSearchResult(name, url, true));
        }
    }

    private static void notifySearchListSuccess(SearchListCallback callback, int seq, List<DanmuSearchResult> results) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onSuccess(results);
            }
        });
    }

    private static void notifySearchListError(SearchListCallback callback, int seq, String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onError(message);
            }
        });
    }

    private static void notifySearchResultSuccess(SearchResultCallback callback, int seq, String danmu) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onSuccess(danmu);
            }
        });
    }

    private static void notifySearchResultError(SearchResultCallback callback, int seq, String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (isCurrentSearch(seq)) callback.onError(message);
            }
        });
    }

    private static String getErrorMessage(Throwable th) {
        String message = th == null ? "" : th.getMessage();
        return TextUtils.isEmpty(message) ? "弹幕搜索失败" : message;
    }

    private static class EpisodeList {
        final JSONArray episodes;
        final boolean isMovie;

        EpisodeList(JSONArray episodes, boolean isMovie) {
            this.episodes = episodes;
            this.isMovie = isMovie;
        }
    }

    private static class EpisodeMatch {
        final String id;
        final String title;
        final int number;

        EpisodeMatch(String id, String title, int number) {
            this.id = id;
            this.title = title;
            this.number = number;
        }
    }

    private static String escapeXml(String text) {
        if (TextUtils.isEmpty(text)) return "";
        return text.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
                .replace(">", "&gt;")
                .replace("<", "&lt;");
    }

    private static String parseUrl(String body) throws Exception {
        if (TextUtils.isEmpty(body)) return "";
        String text = body.trim();
        if (text.startsWith("[")) {
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                String url = object.optString("url", "").trim();
                if (!TextUtils.isEmpty(url)) return url;
            }
        } else if (text.startsWith("{")) {
            return new JSONObject(text).optString("url", "").trim();
        } else if (text.startsWith("http") || text.startsWith("file")) {
            return text;
        }
        return "";
    }
}
