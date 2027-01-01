package com.github.tvbox.osc.api;

import static com.github.tvbox.osc.util.RegexUtils.getPattern;

import android.app.Activity;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;

import com.github.tvbox.osc.player.MediaUriResolver;
import com.github.catvod.crawler.JarLoader;
import com.github.catvod.crawler.JsLoader;
import com.github.catvod.crawler.pyLoader;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.python.IPyLoader;
import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.bean.LiveChannelGroup;
import com.github.tvbox.osc.bean.IJKCode;
import com.github.tvbox.osc.bean.LiveChannelItem;
import com.github.tvbox.osc.bean.LiveSettingGroup;
import com.github.tvbox.osc.bean.LiveSettingItem;
import com.github.tvbox.osc.bean.ParseBean;
import com.github.tvbox.osc.bean.ProxyRule;
import com.github.tvbox.osc.bean.SourceBean;
import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.util.AES;
import com.github.tvbox.osc.util.AdBlocker;
import com.github.tvbox.osc.util.DefaultConfig;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.LocalConfigSources;
import com.github.tvbox.osc.util.M3u8;
import com.github.tvbox.osc.util.MD5;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.Proxy;
import com.github.tvbox.osc.util.VideoParseRuler;
import com.github.tvbox.osc.util.WebSniffRules;
import com.github.tvbox.osc.util.live.TxtSubscribe;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orhanobut.hawk.Hawk;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author pj567
 * @date :2020/12/18
 * @description:
 */
public class ApiConfig {
    private static ApiConfig instance;
    private final LinkedHashMap<String, SourceBean> sourceBeanList;
    /** VPM 模块注册的账号站源，与配置站源并行合并展示，配置切换不清掉。 */
    private final LinkedHashMap<String, SourceBean> moduleSourceList = new LinkedHashMap<>();
    private SourceBean mHomeSource;
    private ParseBean mDefaultParse;
    private final List<LiveChannelGroup> liveChannelGroupList;
    private final List<ParseBean> parseBeanList;
    private List<String> vipParseFlags;
    private Map<String,String> myHosts;
    private List<IJKCode> ijkCodes;
    private String spider = null;
    private String currentPyKey = "";
    private String currentLivePyKey = "";
    private String currentPlaySourceKey = "";
    private String loadedLiveConfigUrl = "";
    public String wallpaper = "";
    public String logo = "";
    private String danmaku = "";

    private final SourceBean emptyHome = new SourceBean();

    private JarLoader jarLoader;
    private synchronized JarLoader jarLoader() {
        com.github.tvbox.osc.security.ExecutionGuard.require("java");
        if (jarLoader == null) jarLoader = new JarLoader();
        return jarLoader;
    }
    private JsLoader jsLoader;
    private synchronized JsLoader jsLoader() {
        com.github.tvbox.osc.security.ExecutionGuard.require("quickjs");
        if (jsLoader == null) jsLoader = new JsLoader();
        return jsLoader;
    }
    private IPyLoader pyLoader;
    private synchronized IPyLoader pyLoader() {
        com.github.tvbox.osc.security.ExecutionGuard.require("python");
        if (pyLoader == null) pyLoader = new pyLoader();
        return pyLoader;
    }
    private final Gson gson;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService configLoadExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService jarLoadExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService danmuSearchExecutor = Executors.newSingleThreadExecutor();
    private final Set<String> warmedSearchSpiderKeys = new HashSet<>();

    private final String userAgent = "okhttp/3.15";

    private ApiConfig() {
        clearLoader();
        sourceBeanList = new LinkedHashMap<>();
        liveChannelGroupList = new ArrayList<>();
        parseBeanList = new ArrayList<>();
        searchSourceBeanList = new ArrayList<>();
        gson = new Gson();
        Hawk.put(HawkConfig.LIVE_GROUP_LIST,new JsonArray());
        loadDefaultConfig();
    }

    public static ApiConfig get() {
        if (instance == null) {
            synchronized (ApiConfig.class) {
                if (instance == null) {
                    instance = new ApiConfig();
                }
            }
        }
        return instance;
    }

    public static String FindResult(String json, String configKey) {
        String content = json;
        try {
            if (AES.isJson(content)) return content;
            Pattern pattern = getPattern("[A-Za-z0-9]{8}\\*\\*");
            Matcher matcher = pattern.matcher(content);
            if(matcher.find()){
                content=content.substring(content.indexOf(matcher.group()) + 10);
                content = new String(Base64.decode(content, Base64.DEFAULT));
            }
            content = content.trim();
            if (content.startsWith("2423")) {
                content = content.replaceAll("\\s+", "");
                String data = content.substring(content.indexOf("2324") + 4, content.length() - 26);
                content = new String(AES.toBytes(content)).toLowerCase();
                String key = AES.rightPadding(content.substring(content.indexOf("$#") + 2, content.indexOf("#$")), "0", 16);
                String iv = AES.rightPadding(content.substring(content.length() - 13), "0", 16);
                json = AES.CBC(data, key, iv);
            }else if (configKey !=null && !AES.isJson(content)) {
                json = AES.ECB(content, configKey);
            }
            else{
                json = content;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return json;
    }

    private static byte[] getImgJar(String body){
        Pattern pattern = getPattern("[A-Za-z0-9]{8}\\*\\*");
        Matcher matcher = pattern.matcher(body);
        if(matcher.find()){
            body = body.substring(body.indexOf(matcher.group()) + 10);
            return Base64.decode(body, Base64.DEFAULT);
        }
        return "".getBytes();
    }

    private String TempKey = null;
    private String configUrl(String apiUrl){
        TempKey = null;
        String configUrl = "", pk = ";pk;";
        apiUrl=apiUrl.replace("file://", "clan://localhost/");
        if (apiUrl.contains(pk)) {
            String[] a = apiUrl.split(pk);
            TempKey = a[1];
            if (apiUrl.startsWith("clan")){
                configUrl = clanToAddress(a[0]);
            }else if (apiUrl.startsWith("http")){
                configUrl = a[0];
            }else {
                configUrl = "http://" + a[0];
            }
        } else if (apiUrl.startsWith("clan")) {
            configUrl = clanToAddress(apiUrl);
        } else if (!apiUrl.startsWith("http")) {
            configUrl = "http://" + apiUrl;
        } else {
            configUrl = apiUrl;
        }
        return configUrl;
    }
    public void loadConfig(boolean useCache, LoadConfigCallback callback, Activity activity) {
        String apiUrl = HistoryHelper.getApiUrl();
        if (apiUrl.isEmpty()) {
            callback.error("-1");
            return;
        }
        if (apiUrl.startsWith("vpm://")) {
            // 模块独占配置：内容由 app-mobile 的 VPM 运行时落盘后经桥接读回。
            ModuleEngineBridge bridge = moduleEngineBridge;
            String json = bridge == null ? null : bridge.loadModuleConfig(apiUrl);
            if (json == null || json.trim().isEmpty()) {
                callback.error("模块配置不可用");
                return;
            }
            try {
                parseJson(apiUrl, json);
                callback.success();
            } catch (Throwable th) {
                callback.error("模块配置解析失败");
            }
            return;
        }
        // The script catalog is regenerated at the same URL whenever custom sources change.
        final boolean allowCachedConfig = !LocalConfigSources.SCRIPT_CATALOG_URL.equals(apiUrl)
                && !LocalConfigSources.isManaged(App.getInstance(), apiUrl);
        File cache = new File(App.getInstance().getFilesDir().getAbsolutePath() + "/" + MD5.encode(apiUrl));
        if (useCache && allowCachedConfig && cache.exists()) {
            try {
                String json = readConfigFile(cache);
                if (switchApiCollectionIfNeeded(apiUrl, json)) {
                    loadConfig(false, callback, activity);
                    return;
                }
                clearApiLinesIfUnmatched(apiUrl);
                parseJson(apiUrl, json);
                callback.success();
                return;
            } catch (Throwable th) {
                th.printStackTrace();
            }
        }
        String configUrl=configUrl(apiUrl);

        final String configKey = TempKey;

        fetchConfigAsync(apiUrl, configUrl, configKey, new ConfigFetchCallback() {
            @Override
            public void success(String json) {
                if (!apiUrl.equals(HistoryHelper.getApiUrl())) {
                    callback.error("接口已切换");
                    return;
                }
                try {
//                            LOG.longI("echo-ConfigJson", json);
                    if (switchApiCollectionIfNeeded(apiUrl, json)) {
                        FileUtils.saveCache(cache,json);
                        loadConfig(false, callback, activity);
                        return;
                    }
                    clearApiLinesIfUnmatched(apiUrl);
                    parseJson(apiUrl, json);
                    FileUtils.saveCache(cache,json);
                    callback.success();
                } catch (Throwable th) {
                    th.printStackTrace();
                    callback.error("配置解析失败");
                }
            }

            @Override
            public void error(String error) {
                if (!apiUrl.equals(HistoryHelper.getApiUrl())) {
                    callback.error("接口已切换");
                    return;
                }
                if (allowCachedConfig && cache.exists()) {
                    try {
                        String json = readConfigFile(cache);
                        if (switchApiCollectionIfNeeded(apiUrl, json)) {
                            loadConfig(false, callback, activity);
                            return;
                        }
                        clearApiLinesIfUnmatched(apiUrl);
                        parseJson(apiUrl, json);
                        callback.success();
                        return;
                    } catch (Throwable th) {
                        th.printStackTrace();
                    }
                }
                callback.error("拉取配置失败\n" + error);
            }
        });
    }

    public void loadLiveConfig(boolean useCache, LoadConfigCallback callback) {
        String apiUrl = HistoryHelper.getLiveApiUrl();
        if (apiUrl.isEmpty()) {
            apiUrl = HistoryHelper.getApiUrl();
        }
        if (apiUrl.isEmpty()) {
            callback.error("-1");
            return;
        }
        final String liveApiUrl = apiUrl;
        final boolean managedLocal = com.github.tvbox.osc.util.LocalConfigSources.isManaged(App.getInstance(), liveApiUrl);
        String liveApiConfigUrl = configUrl(liveApiUrl);
        final String liveConfigKey = TempKey;
        File live_cache = new File(App.getInstance().getFilesDir().getAbsolutePath() + "/" + MD5.encode(liveApiUrl));
        LOG.i("echo-load live config "+liveApiUrl);
        if (useCache && !managedLocal && live_cache.exists()) {
            try {
                parseLiveConfigContent(liveApiUrl, live_cache);
                if (hasLiveConfigResult()) {
                    loadedLiveConfigUrl = liveApiUrl;
                    callback.success();
                    return;
                }
            } catch (Throwable th) {
                th.printStackTrace();
            }
        }
        fetchConfigAsync(liveApiUrl, liveApiConfigUrl, liveConfigKey, new ConfigFetchCallback() {
            @Override
            public void success(String json) {
                try {
                    parseLiveConfigContent(liveApiUrl, json);
                    if (!hasLiveConfigResult()) {
                        callback.error("直播配置解析失败");
                        return;
                    }
                    loadedLiveConfigUrl = liveApiUrl;
                    FileUtils.saveCache(live_cache, json);
                    callback.success();
                } catch (Throwable th) {
                    th.printStackTrace();
                    callback.error("直播配置解析失败");
                }
            }

            @Override
            public void error(String error) {
                if (!managedLocal && live_cache.exists()) {
                    try {
                        parseLiveConfigContent(liveApiUrl, live_cache);
                        if (hasLiveConfigResult()) {
                            loadedLiveConfigUrl = liveApiUrl;
                            callback.success();
                            return;
                        }
                    } catch (Throwable th) {
                        th.printStackTrace();
                    }
                }
                callback.error("直播配置拉取失败\n" + error);
            }
        });
    }

    private boolean hasLiveConfigResult() {
        return liveChannelGroupList != null && !liveChannelGroupList.isEmpty();
    }

    public boolean shouldReloadLiveConfig() {
        String apiUrl = HistoryHelper.getLiveApiUrl();
        if (apiUrl.isEmpty()) apiUrl = HistoryHelper.getApiUrl();
        return liveChannelGroupList == null || liveChannelGroupList.isEmpty() || !apiUrl.equals(loadedLiveConfigUrl);
    }

    public static String getLiveGroupIndexKey() {
        String liveApiUrl = HistoryHelper.getLiveApiUrl();
        if (liveApiUrl == null || liveApiUrl.length() == 0) {
            return HawkConfig.LIVE_GROUP_INDEX;
        }
        return HawkConfig.LIVE_GROUP_INDEX + "_" + MD5.string2MD5(liveApiUrl);
    }

    public static int getLiveGroupIndex() {
        return Hawk.get(getLiveGroupIndexKey(), 0);
    }

    public static void setLiveGroupIndex(int index) {
        Hawk.put(getLiveGroupIndexKey(), index);
    }

    private static final int LOAD_JAR_MAX_RETRY = 1;

    public void loadJar(boolean useCache, String spider, LoadConfigCallback callback) {
        loadJar(useCache, spider, callback, 0);
    }

    private interface JarLoadCallback {
        void complete(boolean success);
    }

    private interface JarDownloadCallback {
        void complete(File file, String error);
    }

    private interface ConfigFetchCallback {
        void success(String body);

        void error(String error);
    }

    private void fetchConfigAsync(final String apiUrl, final String requestUrl, final String configKey, final ConfigFetchCallback callback) {
        configLoadExecutor.execute(new Runnable() {
            @Override
            public void run() {
                String result = "";
                String error = "";
                okhttp3.Response response = null;
                try {
                    okhttp3.Request request = new okhttp3.Request.Builder()
                            .url(requestUrl)
                            .build();
                    okhttp3.OkHttpClient client = OkGoHelper.getDefaultClient();
                    if (client == null) client = com.github.catvod.net.OkHttp.client();
                    response = client.newCall(request).execute();
                    if (!response.isSuccessful()) {
                        error = "HTTP " + response.code();
                        if (com.github.tvbox.osc.util.LocalConfigSources.isManaged(App.getInstance(), apiUrl)) {
                            error = "本地配置读取失败，请检查原文件和读取授权（" + error + "）";
                        }
                    } else if (response.body() == null) {
                        error = "empty body";
                    } else {
                        result = FindResult(response.body().string(), configKey);
                        if (apiUrl.startsWith("clan")) {
                            result = clanContentFix(clanToAddress(apiUrl), result);
                        }
                        result = fixContentPath(apiUrl, result);
                    }
                } catch (Throwable th) {
                    error = th.getMessage();
                    if (TextUtils.isEmpty(error)) error = th.toString();
                } finally {
                    if (response != null) closeQuietly(response.body());
                }
                final String finalResult = result;
                final String finalError = error;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (TextUtils.isEmpty(finalError)) {
                            callback.success(finalResult);
                        } else {
                            callback.error(finalError);
                        }
                    }
                });
            }
        });
    }

    private void loadJarAsync(File file, JarLoadCallback callback) {
        jarLoadExecutor.execute(new Runnable() {
            @Override
            public void run() {
                boolean success = false;
                try {
                    success = file != null && file.exists() && jarLoader().load(file.getAbsolutePath());
                } catch (Throwable th) {
                    LOG.e("echo---jar Loader threw exception: " + th.getMessage());
                }
                final boolean result = success;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.complete(result);
                    }
                });
            }
        });
    }

    private void downloadJarAsync(String url, boolean isJarInImg, File cache, JarDownloadCallback callback) {
        jarLoadExecutor.execute(new Runnable() {
            @Override
            public void run() {
                File result = null;
                String error = "";
                okhttp3.Response response = null;
                InputStream inputStream = null;
                FileOutputStream outputStream = null;
                File temp = new File(cache.getAbsolutePath() + ".tmp");
                try {
                    File cacheDir = cache.getParentFile();
                    if (cacheDir != null && !cacheDir.exists()) cacheDir.mkdirs();
                    if (temp.exists()) temp.delete();
                    okhttp3.Request request = new okhttp3.Request.Builder()
                            .url(url)
                            .header("User-Agent", userAgent)
                            .build();
                    okhttp3.OkHttpClient client = OkGoHelper.getDefaultClient();
                    if (client == null) client = com.github.catvod.net.OkHttp.client();
                    response = client.newCall(request).execute();
                    if (!response.isSuccessful()) {
                        error = "HTTP " + response.code();
                    } else if (response.body() == null) {
                        error = "empty body";
                    } else if (isJarInImg) {
                        String respData = response.body().string();
                        LOG.i("echo---jar Response: " + respData);
                        byte[] imgJar = getImgJar(respData);
                        if (imgJar == null || imgJar.length == 0) {
                            error = "empty img jar";
                        } else {
                            outputStream = new FileOutputStream(temp);
                            outputStream.write(imgJar);
                            outputStream.flush();
                            closeQuietly(outputStream);
                            outputStream = null;
                            result = replaceCache(temp, cache);
                        }
                    } else {
                        inputStream = response.body().byteStream();
                        outputStream = new FileOutputStream(temp);
                        byte[] buffer = new byte[16384];
                        int bytesRead;
                        while ((bytesRead = inputStream.read(buffer)) != -1) {
                            outputStream.write(buffer, 0, bytesRead);
                        }
                        outputStream.flush();
                        closeQuietly(outputStream);
                        outputStream = null;
                        result = replaceCache(temp, cache);
                    }
                } catch (Throwable th) {
                    error = th.getMessage();
                } finally {
                    closeQuietly(inputStream);
                    closeQuietly(outputStream);
                    if (response != null) closeQuietly(response.body());
                    if (result == null && temp.exists()) temp.delete();
                }
                final File finalResult = result;
                final String finalError = error;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.complete(finalResult, finalError);
                    }
                });
            }
        });
    }

    private File replaceCache(File temp, File cache) throws IOException {
        if (cache.exists() && !cache.delete()) {
            LOG.i("echo---delete old jar cache failed:" + cache.getAbsolutePath());
        }
        if (!temp.renameTo(cache)) {
            FileUtils.copyFile(temp, cache);
            temp.delete();
        }
        return cache;
    }

    private void closeQuietly(java.io.Closeable closeable) {
        try {
            if (closeable != null) closeable.close();
        } catch (Throwable ignored) {
        }
    }

    private void loadJar(boolean useCache, String spider, LoadConfigCallback callback, int retryCount) {
        String[] urls = spider.split(";md5;");
        String jarUrl = urls[0];
        final boolean managedLocal = com.github.tvbox.osc.util.LocalConfigSources.isManaged(App.getInstance(), jarUrl);
        String md5 = urls.length > 1 ? urls[1].trim() : "";
        File cache = new File(App.getInstance().getFilesDir().getAbsolutePath() + "/csp/"+MD5.string2MD5(jarUrl)+".jar");

        if (!managedLocal && (!md5.isEmpty() || useCache)) {
            if (cache.exists() && (useCache || MD5.getFileMd5(cache).equalsIgnoreCase(md5))) {
                if (cache.exists()) {
                    loadJarAsync(cache, new JarLoadCallback() {
                        @Override
                        public void complete(boolean success) {
                            if (success) {
                                callback.success();
                            } else {
                                jarLoadWarning(callback, "站源 Jar 加载失败，已继续加载接口");
                            }
                        }
                    });
                    return;
                }
                if (jarLoader().load(cache.getAbsolutePath())) {
                    callback.success();
                } else {
                    jarLoadWarning(callback, "站源 Jar 加载失败，已继续加载接口");
                }
                return;
            }
        } else {
            // 没有 md5 时不再按时间猜缓存：每次都重新拉，换包才能生效；拉失败会退回本地那份
            LOG.i("echo-load jar refresh:" + jarUrl);
        }

        boolean isJarInImg = jarUrl.startsWith("img+");
        jarUrl = jarUrl.replace("img+", "");
        LOG.i("echo-load jar start:"+jarUrl);
        final String requestUrl = jarUrl;
        downloadJarAsync(requestUrl, isJarInImg, cache, new JarDownloadCallback() {
            private boolean retryLoad(String reason) {
                if (retryCount >= LOAD_JAR_MAX_RETRY) return false;
                if (cache.exists() && !cache.delete()) {
                    LOG.i("echo---delete bad jar cache failed:" + cache.getAbsolutePath());
                }
                LOG.i("echo---retry load jar reason:" + reason + " url:" + requestUrl + " retry:" + (retryCount + 1));
                loadJar(false, spider, callback, retryCount+1);
                return true;
            }

            @Override
            public void complete(File file, String error) {
                if (file != null && file.exists()) {
                    loadJarAsync(file, new JarLoadCallback() {
                        @Override
                        public void complete(boolean success) {
                            if (success) {
                                LOG.i("echo---load-jar-success");
                                callback.success();
                            } else {
                                LOG.e("echo---jar Loader returned false");
                                if (retryLoad("loader_false")) return;
                                jarLoadWarning(callback, "站源 Jar 加载失败，已继续加载接口");
                            }
                        }
                    });
                    return;
                }
                if (!TextUtils.isEmpty(error)) {
                    LOG.i("echo---jar Request failed: " + error);
                }
                if (!managedLocal && cache.exists()) {
                    loadJarAsync(cache, new JarLoadCallback() {
                        @Override
                        public void complete(boolean success) {
                            if (success) {
                                callback.success();
                            } else {
                                if (retryLoad("request_error")) return;
                                jarLoadWarning(callback, "站源 Jar 加载失败，已继续加载接口");
                            }
                        }
                    });
                    return;
                }
                if (retryLoad("request_error")) return;
                jarLoadWarning(callback, "站源 Jar 加载失败，已继续加载接口");
            }
        });
    }

    /** Jar 是可选扩展，失败时提示用户但不能阻断主接口配置加载。 */
    private void jarLoadWarning(LoadConfigCallback callback, String message) {
        LOG.i("echo---jar ignored: " + message);
        callback.notice(message);
        callback.success();
    }

    private void parseJson(String apiUrl, File f) throws Throwable {
        parseJson(apiUrl, readConfigFile(f));
    }

    private String readConfigFile(File f) throws Throwable {
        BufferedReader bReader = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String s = "";
        while ((s = bReader.readLine()) != null) {
            sb.append(s + "\n");
        }
        bReader.close();
        return sb.toString();
    }

    private boolean switchApiCollectionIfNeeded(String apiUrl, String jsonStr) {
        ArrayList<String> apiLines = parseApiCollection(jsonStr);
        if (apiLines.isEmpty()) {
            return false;
        }
        String firstApi = HistoryHelper.getApiLineUrl(apiLines.get(0));
        if (TextUtils.isEmpty(firstApi) || firstApi.equals(apiUrl)) {
            return false;
        }
        ArrayList<String> savedLines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        Hawk.put(HawkConfig.API_LINE_LIST, HistoryHelper.mergeApiLines(savedLines, apiLines));
        Hawk.put(HawkConfig.API_LINE_SOURCE, com.github.tvbox.osc.util.ApiLinkCrypto.encryptForStorage(apiUrl));
        HistoryHelper.putApiUrl(firstApi);
        HistoryHelper.setApiHistory(apiUrl);
        String liveApiUrl = HistoryHelper.getLiveApiUrl();
        if (TextUtils.isEmpty(liveApiUrl) || liveApiUrl.equals(apiUrl)) {
            HistoryHelper.putLiveApiUrl(firstApi);
            HistoryHelper.setLiveApiHistory(firstApi);
        }
        return true;
    }

    private ArrayList<String> parseApiCollection(String jsonStr) {
        ArrayList<String> apiLines = new ArrayList<>();
        try {
            String json = trimJsonObject(jsonStr);
            if (TextUtils.isEmpty(json)) {
                return apiLines;
            }
            JsonObject infoJson = gson.fromJson(json, JsonObject.class);
            if (infoJson == null || infoJson.has("sites") || !infoJson.has("urls") || !infoJson.get("urls").isJsonArray()) {
                return apiLines;
            }
            JsonArray urls = infoJson.get("urls").getAsJsonArray();
            for (JsonElement element : urls) {
                String name = "";
                String url = "";
                if (element.isJsonObject()) {
                    JsonObject item = element.getAsJsonObject();
                    name = DefaultConfig.safeJsonString(item, "name", "");
                    url = DefaultConfig.safeJsonString(item, "url", "");
                    if (TextUtils.isEmpty(url)) {
                        url = DefaultConfig.safeJsonString(item, "api", "");
                    }
                } else if (element.isJsonPrimitive()) {
                    url = element.getAsString();
                }
                if (!TextUtils.isEmpty(url)) {
                    apiLines.add(HistoryHelper.buildApiLine(name, url));
                }
            }
        } catch (Throwable ignored) {
        }
        return apiLines;
    }

    private String trimJsonObject(String content) {
        if (content == null) {
            return "";
        }
        String trimContent = content.trim();
        int start = trimContent.indexOf("{");
        int end = trimContent.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return trimContent.substring(start, end + 1);
        }
        return trimContent;
    }

    private void resetConfigData() {
        clearSpiderCache();
        ModuleEngineBridge bridge = moduleEngineBridge;
        if (bridge != null) {
            try { bridge.clearEngines(); } catch (Throwable ignored) {}
        }
        currentPlaySourceKey = "";
        logo = "";
        sourceBeanList.clear();
        liveChannelGroupList.clear();
        parseBeanList.clear();
        searchSourceBeanList = new ArrayList<>();
        configLives = null;
        Hawk.put(HawkConfig.LIVE_GROUP_LIST,new JsonArray());
    }

    private void clearApiLinesIfUnmatched(String apiUrl) {
        // 不再因当前接口不在接口行列表里就清空全部接口行：切到本地聚合
        // （clan sources.json 不在 API_LINE_LIST）时这里会把「影视车」登录接口行
        // 与集合来源一并清掉，用户切不回影视车接口、设置验证锁也解不开。
        // 接口行只增不自动清，用户自己添加/登录生成的接口都保留。
    }

    static String parseSiteCategory(JsonObject obj) {
        String category = DefaultConfig.safeJsonString(obj, "category", "");
        // 部分接口用中文键「类型」声明内容归属（如 短剧），category 为空时兼容读取。
        return category.isEmpty() ? DefaultConfig.safeJsonString(obj, "类型", "") : category;
    }

    private static  String jarCache ="true";
    private void parseJson(String apiUrl, String jsonStr) {
        ModuleEngineBridge bridge = moduleEngineBridge;
        if (bridge != null && jsonStr != null && !apiUrl.startsWith("node://")
                && !apiUrl.startsWith("vpm://")) {
            try {
                String normalized = bridge.normalizeConfig(jsonStr, apiUrl);
                if (normalized != null && !normalized.trim().isEmpty()) jsonStr = normalized;
            } catch (Throwable ignored) {
                // 模块异常不拖垮配置加载，继续走原解析。
            }
        }
        resetConfigData();
        JsonObject infoJson = gson.fromJson(jsonStr, JsonObject.class);
        WebSniffRules.load(infoJson.has("rules") && infoJson.get("rules").isJsonArray()
                ? infoJson.getAsJsonArray("rules") : null,
                infoJson.has("ads") && infoJson.get("ads").isJsonArray() ? infoJson.getAsJsonArray("ads") : null);
        // spider
        spider = DefaultConfig.safeJsonString(infoJson, "spider", "");
        jarCache = DefaultConfig.safeJsonString(infoJson, "jarCache", "true");
        danmaku = DefaultConfig.safeJsonString(infoJson, "danmaku", "");
        // 点播接口自带的直播
        configLives = infoJson.has("lives") && infoJson.get("lives").isJsonArray() ? infoJson.getAsJsonArray("lives") : null;
        // wallpaper
        wallpaper = DefaultConfig.safeJsonString(infoJson, "wallpaper", "");
        // logo
        logo = DefaultConfig.safeJsonString(infoJson, "logo", "");
        // 远端站点源
        SourceBean firstSite = null;
        for (JsonElement opt : infoJson.get("sites").getAsJsonArray()) {
            JsonObject obj = (JsonObject) opt;
            if (!obj.has("key") || !obj.has("type") || !obj.has("api")) {
                LOG.i("echo-skip incomplete site config: " + obj);
                continue;
            }
            SourceBean sb = new SourceBean();
            String siteKey = obj.get("key").getAsString().trim();
            sb.setKey(siteKey);
            sb.setName(obj.has("name")?obj.get("name").getAsString().trim():siteKey);
            sb.setType(obj.get("type").getAsInt());
            sb.setApi(obj.get("api").getAsString().trim());
            sb.setSearchable(DefaultConfig.safeJsonInt(obj, "searchable", 1));
            sb.setQuickSearch(DefaultConfig.safeJsonInt(obj, "quickSearch", 1));
            sb.setPush(DefaultConfig.safeJsonInt(obj, "push", 0));
            sb.setIndexs(DefaultConfig.safeJsonInt(obj, "indexs", 0));
            sb.setChangeable(DefaultConfig.safeJsonInt(obj, "changeable", 1));
            if(siteKey.startsWith("py_")){
                sb.setFilterable(1);
            }else {
                sb.setFilterable(DefaultConfig.safeJsonInt(obj, "filterable", 1));
            }
            sb.setPlayerUrl(DefaultConfig.safeJsonString(obj, "playUrl", ""));
            sb.setExt(DefaultConfig.safeJsonString(obj, "ext", ""));
            sb.setJar(DefaultConfig.safeJsonString(obj, "jar", ""));
            sb.setPlayerType(DefaultConfig.safeJsonInt(obj, "playerType", -1));
            sb.setCategories(DefaultConfig.safeJsonStringList(obj, "categories"));
            sb.setTimeout(DefaultConfig.safeJsonInt(obj, "timeout", 0));
            sb.setClickSelector(DefaultConfig.safeJsonString(obj, "click", ""));
            sb.setStyle(DefaultConfig.safeJsonString(obj, "style", ""));
            sb.setCategory(parseSiteCategory(obj));
            sb.setGenre(DefaultConfig.safeJsonString(obj, "genre", ""));
            sb.setHide(DefaultConfig.safeJsonInt(obj, "hide", 0));
            sb.setHeader(DefaultConfig.safeJsonString(obj, "header", ""));
            if (firstSite == null || (firstSite.getHide() == 1 && sb.getHide() != 1)) firstSite = sb;
            sourceBeanList.put(siteKey, sb);
        }
        applyInjectedSources();
        if (sourceBeanList != null && sourceBeanList.size() > 0) {
            String home = Hawk.get(HawkConfig.HOME_API, "");
            SourceBean sh = getSource(home);
            if (sh == null) {
                assert firstSite != null;
                setSourceBean(firstSite);
            }
            else
                setSourceBean(sh);
        }
        // 需要使用vip解析的flag
        vipParseFlags = DefaultConfig.safeJsonStringList(infoJson, "flags");
        // 解析地址
        parseBeanList.clear();
        if(infoJson.has("parses")){
            JsonArray parses = infoJson.get("parses").getAsJsonArray();
            for (JsonElement opt : parses) {
                JsonObject obj = (JsonObject) opt;
                ParseBean pb = new ParseBean();
                pb.setName(obj.get("name").getAsString().trim());
                pb.setUrl(obj.get("url").getAsString().trim());
                pb.setClick(DefaultConfig.safeJsonString(obj, "click", ""));
                String ext = obj.has("ext") ? obj.get("ext").getAsJsonObject().toString() : "";
                pb.setExt(ext);
                pb.setType(DefaultConfig.safeJsonInt(obj, "type", 0));
                parseBeanList.add(pb);
            }
            if(!parseBeanList.isEmpty())addSuperParse();
        }
        // 获取默认解析
        if (parseBeanList != null && parseBeanList.size() > 0) {
            String defaultParse = Hawk.get(HawkConfig.DEFAULT_PARSE, "");
            if (!TextUtils.isEmpty(defaultParse))
                for (ParseBean pb : parseBeanList) {
                    if (pb.getName().equals(defaultParse))
                        setDefaultParse(pb);
                }
            if (mDefaultParse == null)
                setDefaultParse(parseBeanList.get(0));
        }

        // 直播源
        String live_api_url=HistoryHelper.getLiveApiUrl();
        if(live_api_url.isEmpty() || apiUrl.equals(live_api_url)){
            LOG.i("echo-load-config_live");
            initLiveSettings();
            if(infoJson.has("lives")){
                JsonArray lives_groups=infoJson.get("lives").getAsJsonArray();
                int live_group_index=getLiveGroupIndex();
                if(live_group_index>lives_groups.size()-1)live_group_index=0;
                Hawk.put(HawkConfig.LIVE_GROUP_LIST,lives_groups);
                //加载多源配置
                try {
                    ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
                    for (int i=0; i< lives_groups.size();i++) {
                        JsonObject jsonObject = lives_groups.get(i).getAsJsonObject();
                        String name = jsonObject.has("name")?jsonObject.get("name").getAsString():"线路"+(i+1);
                        LiveSettingItem liveSettingItem = new LiveSettingItem();
                        liveSettingItem.setItemIndex(i);
                        liveSettingItem.setItemName(name);
                        liveSettingItemList.add(liveSettingItem);
                    }
                    liveSettingGroupList.get(5).setLiveSettingItems(liveSettingItemList);
                } catch (Exception e) {
                    // 捕获任何可能发生的异常
                    e.printStackTrace();
                }

                JsonObject livesOBJ = lives_groups.get(live_group_index).getAsJsonObject();
                loadLiveApi(livesOBJ);
            }
        }

        myHosts = new HashMap<>();
        if (infoJson.has("hosts")) {
            JsonArray hostsArray = infoJson.getAsJsonArray("hosts");
            for (int i = 0; i < hostsArray.size(); i++) {
                String entry = hostsArray.get(i).getAsString();
                String[] parts = entry.split("=", 2); // 只分割一次，防止 value 里有 =
                if (parts.length == 2) {
                    myHosts.put(parts[0], parts[1]);
                }
            }
        }

        loadProxyRules(infoJson);

        //video parse rule for host
        if (infoJson.has("rules")) {
            VideoParseRuler.clearRule();
        }
        if (infoJson.has("rules") && infoJson.get("rules").isJsonArray()) {
            for(JsonElement oneHostRule : infoJson.getAsJsonArray("rules")) {
                if (!oneHostRule.isJsonObject()) continue;
                JsonObject obj = (JsonObject) oneHostRule;
                //嗅探过滤规则
                if (obj.has("host") && obj.get("host").isJsonPrimitive()) {
                    String host = obj.get("host").getAsString();
                    if (obj.has("rule") && obj.get("rule").isJsonArray()) {
                        JsonArray ruleJsonArr = obj.getAsJsonArray("rule");
                        ArrayList<String> rule = new ArrayList<>();
                        for (JsonElement one : ruleJsonArr) {
                            if (!one.isJsonPrimitive()) continue;
                            String oneRule = one.getAsString();
                            rule.add(oneRule);
                        }
                        if (rule.size() > 0) {
                            VideoParseRuler.addHostRule(host, rule);
                        }
                    }
                    if (obj.has("filter") && obj.get("filter").isJsonArray()) {
                        JsonArray filterJsonArr = obj.getAsJsonArray("filter");
                        ArrayList<String> filter = new ArrayList<>();
                        for (JsonElement one : filterJsonArr) {
                            if (!one.isJsonPrimitive()) continue;
                            String oneFilter = one.getAsString();
                            filter.add(oneFilter);
                        }
                        if (filter.size() > 0) {
                            VideoParseRuler.addHostFilter(host, filter);
                        }
                    }
                }
                //广告过滤规则
                if (obj.has("hosts") && obj.get("hosts").isJsonArray()
                        && obj.has("regex") && obj.get("regex").isJsonArray()) {
                    ArrayList<String> rule = new ArrayList<>();
                    ArrayList<String> ads = new ArrayList<>();
                    JsonArray regexArray = obj.getAsJsonArray("regex");
                    for (JsonElement one : regexArray) {
                        if (!one.isJsonPrimitive()) continue;
                        String regex = one.getAsString();
                        if (M3u8.isAd(regex)) ads.add(regex);
                        else rule.add(regex);
                    }
                    JsonArray array = obj.getAsJsonArray("hosts");
                    for (JsonElement one : array) {
                        if (!one.isJsonPrimitive()) continue;
                        String host = one.getAsString();
                        VideoParseRuler.addHostRule(host, rule);
                        VideoParseRuler.addHostRegex(host, ads);
                    }
                }
                //嗅探脚本规则 如 click
                if (obj.has("hosts") && obj.get("hosts").isJsonArray()
                        && obj.has("script") && obj.get("script").isJsonArray()) {
                    ArrayList<String> scripts = new ArrayList<>();
                    JsonArray scriptArray = obj.getAsJsonArray("script");
                    for (JsonElement one : scriptArray) {
                        if (!one.isJsonPrimitive()) continue;
                        String script = one.getAsString();
                        scripts.add(script);
                    }
                    JsonArray array = obj.getAsJsonArray("hosts");
                    for (JsonElement one : array) {
                        if (!one.isJsonPrimitive()) continue;
                        String host = one.getAsString();
                        VideoParseRuler.addHostScript(host, scripts);
                    }
                }
            }
        }

        if (infoJson.has("doh")) {
            String doh_json = infoJson.getAsJsonArray("doh").toString();
            if(!Hawk.get(HawkConfig.DOH_JSON, "").equals(doh_json)){
                Hawk.put(HawkConfig.DOH_URL, 0);
                Hawk.put(HawkConfig.DOH_JSON,doh_json);
            }
        }else {
            Hawk.put(HawkConfig.DOH_JSON,"");
        }
        OkGoHelper.setDnsList();
        LOG.i("echo-api-config-----------load");
        //追加的广告拦截
        if(infoJson.has("ads") && infoJson.get("ads").isJsonArray()){
            for (JsonElement host : infoJson.getAsJsonArray("ads")) {
                if (!host.isJsonPrimitive()) continue;
                if(!AdBlocker.hasHost(host.getAsString())){
                    AdBlocker.addAdHost(host.getAsString());
                }
            }
        }
    }

    private void loadDefaultConfig() {
        String defaultIJKADS="{\"ijk\":[{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":1,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"0\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"软解码\"},{\"options\":[{\"name\":\"opensles\",\"category\":4,\"value\":\"0\"},{\"name\":\"framedrop\",\"category\":4,\"value\":\"1\"},{\"name\":\"soundtouch\",\"category\":4,\"value\":\"1\"},{\"name\":\"start-on-prepared\",\"category\":4,\"value\":\"1\"},{\"name\":\"fflags\",\"category\":1,\"value\":\"fastseek\"},{\"name\":\"skip_loop_filter\",\"category\":2,\"value\":\"48\"},{\"name\":\"reconnect\",\"category\":1,\"value\":\"1\"},{\"name\":\"enable-accurate-seek\",\"category\":4,\"value\":\"0\"},{\"name\":\"mediacodec\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-all-videos\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-auto-rotate\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-handle-resolution-change\",\"category\":4,\"value\":\"1\"},{\"name\":\"mediacodec-hevc\",\"category\":4,\"value\":\"1\"},{\"name\":\"max-buffer-size\",\"category\":4,\"value\":\"15728640\"}],\"group\":\"硬解码\"}],\"ads\":[\"mimg.0c1q0l.cn\",\"www.googletagmanager.com\",\"www.google-analytics.com\",\"mc.usihnbcq.cn\",\"mg.g1mm3d.cn\",\"mscs.svaeuzh.cn\",\"cnzz.hhttm.top\",\"tp.vinuxhome.com\",\"cnzz.mmstat.com\",\"www.baihuillq.com\",\"s23.cnzz.com\",\"z3.cnzz.com\",\"c.cnzz.com\",\"stj.v1vo.top\",\"z12.cnzz.com\",\"img.mosflower.cn\",\"tips.gamevvip.com\",\"ehwe.yhdtns.com\",\"xdn.cqqc3.com\",\"www.jixunkyy.cn\",\"sp.chemacid.cn\",\"hm.baidu.com\",\"s9.cnzz.com\",\"z6.cnzz.com\",\"um.cavuc.com\",\"mav.mavuz.com\",\"wofwk.aoidf3.com\",\"z5.cnzz.com\",\"xc.hubeijieshikj.cn\",\"tj.tianwenhu.com\",\"xg.gars57.cn\",\"k.jinxiuzhilv.com\",\"cdn.bootcss.com\",\"ppl.xunzhuo123.com\",\"xomk.jiangjunmh.top\",\"img.xunzhuo123.com\",\"z1.cnzz.com\",\"s13.cnzz.com\",\"xg.huataisangao.cn\",\"z7.cnzz.com\",\"xg.huataisangao.cn\",\"z2.cnzz.com\",\"s96.cnzz.com\",\"q11.cnzz.com\",\"thy.dacedsfa.cn\",\"xg.whsbpw.cn\",\"s19.cnzz.com\",\"z8.cnzz.com\",\"s4.cnzz.com\",\"f5w.as12df.top\",\"ae01.alicdn.com\",\"www.92424.cn\",\"k.wudejia.com\",\"vivovip.mmszxc.top\",\"qiu.xixiqiu.com\",\"cdnjs.hnfenxun.com\",\"cms.qdwght.com\"]}";
        JsonObject defaultJson=gson.fromJson(defaultIJKADS, JsonObject.class);
        // 广告地址
        if(AdBlocker.isEmpty()){
            //默认广告拦截
            for (JsonElement host : defaultJson.getAsJsonArray("ads")) {
                AdBlocker.addAdHost(host.getAsString());
            }
        }
        // IJK解码配置
        if(ijkCodes==null){
            ijkCodes = new ArrayList<>();
            boolean foundOldSelect = false;
            String ijkCodec = Hawk.get(HawkConfig.IJK_CODEC, "硬解码");
            JsonArray ijkJsonArray = defaultJson.get("ijk").getAsJsonArray();
            for (JsonElement opt : ijkJsonArray) {
                JsonObject obj = (JsonObject) opt;
                String name = obj.get("group").getAsString();
                LinkedHashMap<String, String> baseOpt = new LinkedHashMap<>();
                for (JsonElement cfg : obj.get("options").getAsJsonArray()) {
                    JsonObject cObj = (JsonObject) cfg;
                    String key = cObj.get("category").getAsString() + "|" + cObj.get("name").getAsString();
                    String val = cObj.get("value").getAsString();
                    baseOpt.put(key, val);
                }
                IJKCode codec = new IJKCode();
                codec.setName(name);
                codec.setOption(baseOpt);
                if (name.equals(ijkCodec) || TextUtils.isEmpty(ijkCodec)) {
                    codec.selected(true);
                    ijkCodec = name;
                    foundOldSelect = true;
                } else {
                    codec.selected(false);
                }
                ijkCodes.add(codec);
            }
            if (!foundOldSelect && ijkCodes.size() > 0) {
                ijkCodes.get(0).selected(true);
            }
        }
        LOG.i("echo-default-config-----------load");
    }
    private void parseLiveConfigContent(String apiUrl, File f) throws Throwable {
        BufferedReader bReader = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String s = "";
        while ((s = bReader.readLine()) != null) {
            sb.append(s + "\n");
        }
        bReader.close();
        parseLiveConfigContent(apiUrl, sb.toString());
    }

    private void parseLiveConfigContent(String apiUrl, String content) {
        String jsonContent = trimJsonObject(content);
        if (!TextUtils.isEmpty(jsonContent)) {
            try {
                JsonObject infoJson = gson.fromJson(jsonContent, JsonObject.class);
                if (infoJson != null && infoJson.has("lives")) {
                    parseLiveJson(apiUrl, jsonContent);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        if (isLiveJsonContent(content)) {
            parseLiveJson(apiUrl, jsonContent);
        } else {
            parseLiveText(apiUrl, content);
        }
    }

    private boolean isLiveJsonContent(String content) {
        if (content == null) return false;
        String text = content.trim();
        if (text.startsWith("\ufeff")) text = text.substring(1).trim();
        return text.startsWith("{");
    }

    private void parseLiveText(String apiUrl, String content) {
        liveChannelGroupList.clear();
        liveSiteMap.clear();
        liveSpider = "";
        currentLiveSpider = "";
        currentLivePyKey = "";
        initLiveSettings();
        Hawk.put(HawkConfig.LIVE_GROUP_LIST, new JsonArray());
        Hawk.put(HawkConfig.EPG_URL, extractLiveTextEpg(content));
        Hawk.put(HawkConfig.LIVE_PLAY_TYPE, Hawk.get(HawkConfig.PLAY_TYPE, 2));
        Hawk.put(HawkConfig.LIVE_WEB_HEADER, null);
        JsonArray livesArray = TxtSubscribe.parseToJsonArray(content);
        loadLives(livesArray);
        LOG.i("echo-live-text-config-----------load:" + apiUrl);
    }

    private String extractLiveTextEpg(String content) {
        if (content == null) return "";
        String text = content.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n");
        for (String line : lines) {
            line = line.trim();
            if (line.startsWith("\ufeff")) line = line.substring(1).trim();
            if (!line.startsWith("#EXTM3U")) continue;
            String epg = extractQuotedAttr(line, "x-tvg-url");
            if (epg.isEmpty()) epg = extractQuotedAttr(line, "tvg-url");
            if (epg.isEmpty()) epg = extractQuotedAttr(line, "url-tvg");
            return epg;
        }
        return "";
    }

    private String extractQuotedAttr(String line, String key) {
        String token = key + "=\"";
        int start = line.indexOf(token);
        if (start < 0) return "";
        start += token.length();
        int end = line.indexOf("\"", start);
        if (end < 0) return "";
        return line.substring(start, end).trim();
    }

    private String liveSpider="";
    /** 点播接口里带的 lives，移动端据此自动登记直播源 */
    private JsonArray configLives;
    /** 直播配置里自带的站点：点播接口是别的配置时，直播的 py 爬虫还得从这里取 */
    private final LinkedHashMap<String, JsonObject> liveSiteMap = new LinkedHashMap<>();

    private void parseLiveJson(String apiUrl, String jsonStr) {
        liveChannelGroupList.clear();
        JsonObject infoJson = gson.fromJson(jsonStr, JsonObject.class);
        // spider
        liveSpider = DefaultConfig.safeJsonString(infoJson, "spider", "");
        parseLiveSites(infoJson);
        // 直播源
        initLiveSettings();
        if(infoJson.has("lives")){
            JsonArray lives_groups=infoJson.get("lives").getAsJsonArray();

            int live_group_index=getLiveGroupIndex();
            if(live_group_index>lives_groups.size()-1)live_group_index=0;
            Hawk.put(HawkConfig.LIVE_GROUP_LIST,lives_groups);
            //加载多源配置
            try {
                ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
                for (int i=0; i< lives_groups.size();i++) {
                    JsonObject jsonObject = lives_groups.get(i).getAsJsonObject();
                    String name = jsonObject.has("name")?jsonObject.get("name").getAsString():"线路"+(i+1);
                    LiveSettingItem liveSettingItem = new LiveSettingItem();
                    liveSettingItem.setItemIndex(i);
                    liveSettingItem.setItemName(name);
                    liveSettingItemList.add(liveSettingItem);
                }
                liveSettingGroupList.get(5).setLiveSettingItems(liveSettingItemList);
            } catch (Exception e) {
                // 捕获任何可能发生的异常
                e.printStackTrace();
            }

            JsonObject livesOBJ = lives_groups.get(live_group_index).getAsJsonObject();
            loadLiveApi(livesOBJ);
        }

        myHosts = new HashMap<>();
        if (infoJson.has("hosts")) {
            JsonArray hostsArray = infoJson.getAsJsonArray("hosts");
            for (int i = 0; i < hostsArray.size(); i++) {
                String entry = hostsArray.get(i).getAsString();
                String[] parts = entry.split("=", 2); // 只分割一次，防止 value 里有 =
                if (parts.length == 2) {
                    myHosts.put(parts[0], parts[1]);
                }
            }
        }
        LOG.i("echo-api-live-config-----------load");
    }

    private void parseLiveSites(JsonObject infoJson) {
        liveSiteMap.clear();
        if (!infoJson.has("sites") || !infoJson.get("sites").isJsonArray()) return;
        for (JsonElement opt : infoJson.getAsJsonArray("sites")) {
            if (!opt.isJsonObject()) continue;
            JsonObject obj = opt.getAsJsonObject();
            if (!obj.has("key") || !obj.has("api")) continue;
            liveSiteMap.put(obj.get("key").getAsString().trim(), obj);
        }
    }

    /** 直播配置里的 py 站点 key（含点播接口里已有的 py 站点），按出现顺序去重 */
    public List<String> getPySiteKeys() {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (SourceBean bean : getSourceBeanList()) {
            if (bean.getSpiderApi().contains(".py")) keys.add(bean.getKey());
        }
        for (Map.Entry<String, JsonObject> entry : liveSiteMap.entrySet()) {
            String api = DefaultConfig.safeJsonString(entry.getValue(), "api", "");
            if (api.contains(".py")) keys.add(entry.getKey());
        }
        return new ArrayList<>(keys);
    }

    private JsonObject liveSite(String key) {
        if (TextUtils.isEmpty(key)) return null;
        JsonObject obj = liveSiteMap.get(key);
        if (obj != null) return obj;
        // 直播配置的站点 key 有时带前缀，按 api 里的文件名再对一次
        for (Map.Entry<String, JsonObject> entry : liveSiteMap.entrySet()) {
            if (entry.getKey().endsWith(key) || key.endsWith(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private final List<LiveSettingGroup> liveSettingGroupList = new ArrayList<>();
    private void initLiveSettings() {
        ArrayList<String> groupNames = new ArrayList<>(Arrays.asList("线路选择", "画面比例", "播放解码", "超时换源", "偏好设置", "多源切换", "配置切换"));
        ArrayList<ArrayList<String>> itemsArrayList = new ArrayList<>();
        ArrayList<String> sourceItems = new ArrayList<>();
        ArrayList<String> scaleItems = new ArrayList<>(Arrays.asList("默认", "16:9", "4:3", "填充", "原始", "裁剪"));
        ArrayList<String> playerDecoderItems = new ArrayList<>(Arrays.asList("ijk硬解", "ijk软解", "exo"));
        ArrayList<String> timeoutItems = new ArrayList<>(Arrays.asList("5s", "10s", "15s", "20s", "25s", "30s"));
        ArrayList<String> personalSettingItems = new ArrayList<>(Arrays.asList("显示时间", "显示网速", "换台反转", "跨选分类"));
        ArrayList<String> yumItems = new ArrayList<>();
        ArrayList<String> liveApiHistoryItems = new ArrayList<>();

        itemsArrayList.add(sourceItems);
        itemsArrayList.add(scaleItems);
        itemsArrayList.add(playerDecoderItems);
        itemsArrayList.add(timeoutItems);
        itemsArrayList.add(personalSettingItems);
        itemsArrayList.add(yumItems);
        itemsArrayList.add(liveApiHistoryItems);

        liveSettingGroupList.clear();
        for (int i = 0; i < groupNames.size(); i++) {
            LiveSettingGroup liveSettingGroup = new LiveSettingGroup();
            ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
            liveSettingGroup.setGroupIndex(i);
            liveSettingGroup.setGroupName(groupNames.get(i));
            for (int j = 0; j < itemsArrayList.get(i).size(); j++) {
                LiveSettingItem liveSettingItem = new LiveSettingItem();
                liveSettingItem.setItemIndex(j);
                liveSettingItem.setItemName(itemsArrayList.get(i).get(j));
                liveSettingItemList.add(liveSettingItem);
            }
            liveSettingGroup.setLiveSettingItems(liveSettingItemList);
            liveSettingGroupList.add(liveSettingGroup);
        }
        refreshLiveApiHistoryItems();
    }

    public List<LiveSettingGroup> getLiveSettingGroupList() {
        return liveSettingGroupList;
    }

    public void refreshLiveApiHistoryItems() {
        if (liveSettingGroupList.size() < 7) return;
        ArrayList<LiveSettingItem> liveSettingItemList = new ArrayList<>();
        ArrayList<String> history = HistoryHelper.getLiveApiHistory();
        for (int i = 0; i < history.size(); i++) {
            LiveSettingItem liveSettingItem = new LiveSettingItem();
            liveSettingItem.setItemIndex(i);
            liveSettingItem.setItemName(history.get(i));
            liveSettingItemList.add(liveSettingItem);
        }
        liveSettingGroupList.get(6).setLiveSettingItems(liveSettingItemList);
    }

    public void loadLives(JsonArray livesArray) {
        liveChannelGroupList.clear();
        int groupIndex = 0;
        int channelIndex = 0;
        int channelNum = 0;
        for (JsonElement groupElement : livesArray) {
            LiveChannelGroup liveChannelGroup = new LiveChannelGroup();
            liveChannelGroup.setLiveChannels(new ArrayList<LiveChannelItem>());
            liveChannelGroup.setGroupIndex(groupIndex++);
            String groupName = ((JsonObject) groupElement).get("group").getAsString().trim();
            String[] splitGroupName = groupName.split("_", 2);
            liveChannelGroup.setGroupName(splitGroupName[0]);
            if (splitGroupName.length > 1)
                liveChannelGroup.setGroupPassword(splitGroupName[1]);
            else
                liveChannelGroup.setGroupPassword("");
            channelIndex = 0;
            for (JsonElement channelElement : ((JsonObject) groupElement).get("channels").getAsJsonArray()) {
                JsonObject obj = (JsonObject) channelElement;
                LiveChannelItem liveChannelItem = new LiveChannelItem();
                liveChannelItem.setChannelName(obj.get("name").getAsString().trim());
                liveChannelItem.setChannelLogo(DefaultConfig.safeJsonString(obj, "logo", ""));
                liveChannelItem.setChannelEpg(DefaultConfig.safeJsonString(obj, "epg", ""));
                liveChannelItem.setChannelUa(DefaultConfig.safeJsonString(obj, "ua", ""));
                liveChannelItem.setChannelClick(DefaultConfig.safeJsonString(obj, "click", ""));
                liveChannelItem.setChannelFormat(DefaultConfig.safeJsonString(obj, "format", ""));
                liveChannelItem.setChannelOrigin(DefaultConfig.safeJsonString(obj, "origin", ""));
                liveChannelItem.setChannelReferer(DefaultConfig.safeJsonString(obj, "referer", ""));
                liveChannelItem.setChannelTvgId(DefaultConfig.safeJsonString(obj, "tvg-id", ""));
                liveChannelItem.setChannelTvgName(DefaultConfig.safeJsonString(obj, "tvg-name", ""));
                if (obj.has("parse")) {
                    try {
                        liveChannelItem.setChannelParse(obj.get("parse").getAsInt());
                    } catch (Throwable ignored) {
                    }
                }
                if (obj.has("catchup")) {
                    JsonObject catchupObj = new JsonObject();
                    if (obj.get("catchup").isJsonObject()) {
                        catchupObj = obj.getAsJsonObject("catchup");
                    } else {
                        catchupObj.addProperty("type", obj.get("catchup").getAsString());
                        if (obj.has("catchup-source")) catchupObj.addProperty("source", obj.get("catchup-source").getAsString());
                        if (obj.has("catchup-replace")) catchupObj.addProperty("replace", obj.get("catchup-replace").getAsString());
                    }
                    liveChannelItem.setChannelCatchup(catchupObj);
                }
                if (obj.has("header") && obj.get("header").isJsonObject()) {
                    JsonObject headerObj = obj.getAsJsonObject("header");
                    HashMap<String, String> channelHeader = new HashMap<>();
                    for (Map.Entry<String, JsonElement> entry : headerObj.entrySet()) {
                        channelHeader.put(entry.getKey(), entry.getValue().getAsString());
                    }
                    liveChannelItem.setChannelHeader(channelHeader);
                }
                ArrayList<String> urls = DefaultConfig.safeJsonStringList(obj, "urls");
                ArrayList<String> sourceNames = new ArrayList<>();
                ArrayList<String> sourceUrls = new ArrayList<>();
                int sourceIndex = 1;
                for (String url : urls) {
                    String[] splitText = url.split("\\$", 2);
                    sourceUrls.add(splitText[0]);
                    if (splitText.length > 1)
                        sourceNames.add(splitText[1]);
                    else
                        sourceNames.add("源" + Integer.toString(sourceIndex));
                    sourceIndex++;
                }
                liveChannelItem.setChannelSourceNames(sourceNames);
                liveChannelItem.setChannelUrls(sourceUrls);
                if (mergeLiveChannel(liveChannelGroup.getLiveChannels(), liveChannelItem)) {
                    liveChannelItem.setChannelIndex(channelIndex++);
                    liveChannelItem.setChannelNum(++channelNum);
                }
            }
            liveChannelGroupList.add(liveChannelGroup);
        }
    }

    private boolean mergeLiveChannel(ArrayList<LiveChannelItem> channelItems, LiveChannelItem newItem) {
        LiveChannelItem oldItem = findLiveChannel(channelItems, newItem.getChannelName());
        if (oldItem == null) {
            channelItems.add(newItem);
            return true;
        }
        mergeLiveChannelUrls(oldItem, newItem);
        return false;
    }

    private LiveChannelItem findLiveChannel(ArrayList<LiveChannelItem> channelItems, String channelName) {
        for (LiveChannelItem item : channelItems) {
            if (channelName != null && channelName.equals(item.getChannelName())) return item;
        }
        return null;
    }

    private void mergeLiveChannelUrls(LiveChannelItem oldItem, LiveChannelItem newItem) {
        ArrayList<String> oldUrls = oldItem.getChannelUrls();
        ArrayList<String> oldSourceNames = oldItem.getChannelSourceNames();
        if (oldUrls == null) {
            oldUrls = new ArrayList<>();
            oldItem.setChannelUrls(oldUrls);
        }
        if (oldSourceNames == null) {
            oldSourceNames = new ArrayList<>();
            oldItem.setChannelSourceNames(oldSourceNames);
        }
        while (oldSourceNames.size() < oldUrls.size()) {
            oldSourceNames.add("源" + Integer.toString(oldSourceNames.size() + 1));
        }
        ArrayList<String> newUrls = newItem.getChannelUrls();
        ArrayList<String> newSourceNames = newItem.getChannelSourceNames();
        if (newUrls == null) return;
        for (int i = 0; i < newUrls.size(); i++) {
            String url = newUrls.get(i);
            if (oldUrls.contains(url)) continue;
            oldUrls.add(url);
            if (newSourceNames != null && i < newSourceNames.size()) {
                oldSourceNames.add(newSourceNames.get(i));
            } else {
                oldSourceNames.add("源" + Integer.toString(oldSourceNames.size() + 1));
            }
        }
        oldItem.setChannelUrls(oldUrls);
        oldItem.setChannelSourceNames(oldSourceNames);
    }

    public void loadLiveApi(JsonObject livesOBJ) {
        try {
            LOG.i("echo-loadLiveApi");
            liveChannelGroupList.clear();
            currentLiveSpider = "";
            currentLivePyKey = "";
            String lives = livesOBJ.toString();
            int index = lives.indexOf("proxy://");
            String url;
            if (index != -1) {
                int endIndex = lives.lastIndexOf("\"");
                url = lives.substring(index, endIndex);
                url = DefaultConfig.checkReplaceProxy(url);
                String extUrl = Uri.parse(url).getQueryParameter("ext");
                if (extUrl != null && !extUrl.isEmpty()) {
                    String extUrlFix;
                    if(extUrl.startsWith("http") || extUrl.startsWith("clan://")){
                        extUrlFix = extUrl;
                    }else {
                        extUrlFix = new String(Base64.decode(extUrl, Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP), "UTF-8");
                    }
                    extUrlFix = Base64.encodeToString(extUrlFix.getBytes("UTF-8"), Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP);
                    url = url.replace(extUrl, extUrlFix);
                }
            } else {
                String api = livesOBJ.has("api") ? livesOBJ.get("api").getAsString().trim() : "";
                String type = livesOBJ.has("type") ? livesOBJ.get("type").getAsString() : (isLiveSpiderApi(api) ? "3" : "0");
                if(type.equals("0") || type.equals("3")){
                    url = livesOBJ.has("url")?livesOBJ.get("url").getAsString():"";
                    if(url.isEmpty())url=api;
                    LOG.i("echo-liveurl"+url);
                    if(!url.startsWith("http://127.0.0.1")){
                        // clan://、file:// 本地直播文件也要编码进 ext，不然解码端按 base64 解成乱码
                        if(url.startsWith("http") || url.startsWith("clan://") || url.startsWith("file://")){
                            url = Base64.encodeToString(url.getBytes("UTF-8"), Base64.DEFAULT | Base64.URL_SAFE | Base64.NO_WRAP);
                        }
                        url ="http://127.0.0.1:9978/proxy?do=live&type=txt&ext="+url;
                    }
                    if(type.equals("3")){
                        String jarUrl = livesOBJ.has("jar")?livesOBJ.get("jar").getAsString().trim():"";
                        LOG.i("echo-liveApi1"+api);
                        if(api.contains(".py")){
                            LOG.i("echo-pyLoader().getSpider");
                            String ext="";
                            if(livesOBJ.has("ext") && (livesOBJ.get("ext").isJsonObject() || livesOBJ.get("ext").isJsonArray())){
                                ext=livesOBJ.get("ext").toString();
                            }else {
                                ext=DefaultConfig.safeJsonString(livesOBJ, "ext", "");
                            }

                            currentLivePyKey = MD5.string2MD5(api);
                            currentLiveSpider = api;
                            pyLoader().getSpider(currentLivePyKey,api,ext);
                        } else if (api.contains(".js")) {
                            LOG.i("echo-jsLoader().getSpider");
                            String ext="";
                            if(livesOBJ.has("ext") && (livesOBJ.get("ext").isJsonObject() || livesOBJ.get("ext").isJsonArray())){
                                ext=livesOBJ.get("ext").toString();
                            }else {
                                ext=DefaultConfig.safeJsonString(livesOBJ, "ext", "");
                            }
                            currentLiveSpider = api;
                            jsLoader().getSpider(MD5.string2MD5(api), api, ext, jarUrl);
                        }
                        if(!jarUrl.isEmpty() && !isLiveSpiderApi(api)){
                            jarLoader().loadLiveJar(jarUrl);
                            if (TextUtils.isEmpty(currentLiveSpider)) {
                                currentLiveSpider = jarUrl;
                            }
                        }else if(!liveSpider.isEmpty() && !isLiveSpiderApi(api)){
                            jarLoader().loadLiveJar(liveSpider);
                            if (TextUtils.isEmpty(currentLiveSpider)) {
                                currentLiveSpider = liveSpider;
                            }
                        }
                    }
                }else {
                    liveChannelGroupList.clear();
                    return;
                }
            }
            //设置epg
            if(livesOBJ.has("epg")){
                String epg =livesOBJ.get("epg").getAsString();
                Hawk.put(HawkConfig.EPG_URL,epg);
            }else {
                Hawk.put(HawkConfig.EPG_URL,"");
            }
            //直播播放器类型
            if(livesOBJ.has("playerType")){
                String livePlayType =livesOBJ.get("playerType").getAsString();
                Hawk.put(HawkConfig.LIVE_PLAY_TYPE,livePlayType);
            }else {
                Hawk.put(HawkConfig.LIVE_PLAY_TYPE,Hawk.get(HawkConfig.PLAY_TYPE, 2));
            }
            //设置UA
            if(livesOBJ.has("timeout")){
                int timeout = Math.max(5, Math.min(30, livesOBJ.get("timeout").getAsInt()));
                Hawk.put(HawkConfig.LIVE_CONNECT_TIMEOUT, (timeout + 4) / 5 - 1);
            }
            if(livesOBJ.has("header")) {
                JsonObject headerObj = livesOBJ.getAsJsonObject("header");
                HashMap<String, String> liveHeader = new HashMap<>();
                for (Map.Entry<String, JsonElement> entry : headerObj.entrySet()) {
                    liveHeader.put(entry.getKey(), entry.getValue().getAsString());
                }
                Hawk.put(HawkConfig.LIVE_WEB_HEADER, liveHeader);
            } else if(livesOBJ.has("ua")) {
                String ua = livesOBJ.get("ua").getAsString();
                HashMap<String,String> liveHeader = new HashMap<>();
                liveHeader.put("User-Agent", ua);
                Hawk.put(HawkConfig.LIVE_WEB_HEADER, liveHeader);
            }else {
                Hawk.put(HawkConfig.LIVE_WEB_HEADER,null);
            }
            LiveChannelGroup liveChannelGroup = new LiveChannelGroup();
            liveChannelGroup.setGroupName(url);
            liveChannelGroupList.clear();
            liveChannelGroupList.add(liveChannelGroup);
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }

    private String currentLiveSpider;
    public void setLiveJar(String liveJar)
    {
        if(liveJar.contains(".py")){
            currentLivePyKey = MD5.string2MD5(liveJar);
            pyLoader().getSpider(currentLivePyKey, liveJar, "");
            pyLoader().setRecentPyKey(currentLivePyKey);
        }else if(liveJar.contains(".js")){
            jsLoader().getSpider(MD5.string2MD5(liveJar), liveJar, "", "");
        }else {
            String jarUrl=!liveJar.isEmpty()?liveJar:liveSpider;
            jarLoader().setRecentJarKey(MD5.string2MD5(jarUrl));
        }
        currentLiveSpider=liveJar;
    }

    public String getSpider() {
        return spider;
    }

    public String getDanmaku() {
        return danmaku == null ? "" : danmaku;
    }

    public Spider getCSP(SourceBean sourceBean) {
        if (nodeSpiderFactory != null && isNodeJsSource(sourceBean)) {
            currentPyKey = "";
            return nodeSpiderFactory.create(sourceBean);
        }
        ModuleEngineBridge bridge = moduleEngineBridge;
        if (bridge != null) {
            try {
                Spider moduleSpider = bridge.createSpider(sourceBean);
                if (moduleSpider != null) {
                    currentPyKey = "";
                    return moduleSpider;
                }
            } catch (Throwable ignored) {
                // 模块引擎异常时继续内置加载器，不弹窗。
            }
        }
        String spiderApi = sourceBean.getSpiderApi();
        // 本地注入脚本（短剧/小说/漫画/听书）直读磁盘文件，不绕本机文件服务器下载：
        // clan/127 地址要先起服务器再 HTTP 拉脚本，服务器没起、端口变了或中文名
        // 编码对不上时脚本加载失败，四类本地源一起空白。文件在就走 file://。
        String scriptApi = localScriptFileApi(sourceBean.getApi());
        if (spiderApi.endsWith(".js") || spiderApi.contains(".js?")){
            currentPyKey = "";
            return jsLoader().getSpider(sourceBean.getKey(), scriptApi, sourceBean.getExt(), sourceBean.getJar());
        }
        else if (spiderApi.contains(".py")) {
            currentPyKey = sourceBean.getKey();
            pyLoader().setRecentPyKey(currentPyKey);
            return pyLoader().getSpider(sourceBean.getKey(), scriptApi, sourceBean.getExt());
        }
        else {
            currentPyKey = "";
            return jarLoader().getSpider(sourceBean.getKey(), sourceBean.getApi(), sourceBean.getExt(), sourceBean.getJar());
        }
    }


    /** 本地 .py/.js 脚本地址统一换成磁盘 file://（文件不存在时原样返回走原链路）。 */
    static String localScriptFileApi(String api) {
        if (api == null) return "";
        String value = api.trim();
        String query = "";
        int q = value.indexOf('?');
        String path = q >= 0 ? value.substring(0, q) : value;
        if (q >= 0) query = value.substring(q);
        String lower = path.toLowerCase();
        if (!lower.endsWith(".py") && !lower.endsWith(".js")) return api;
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        String filePath = null;
        Matcher localFile = LOCAL_FILE_URL.matcher(path);
        if (path.startsWith("clan://localhost/")) {
            filePath = root + "/" + Uri.decode(path.substring("clan://localhost/".length()));
        } else if (localFile.matches()) {
            filePath = root + "/" + Uri.decode(localFile.group(1));
        } else if (path.startsWith("file://")) {
            filePath = Uri.decode(path.substring("file://".length()));
            if (!filePath.startsWith("/")) filePath = "/" + filePath;
        } else if (path.startsWith("/")) {
            filePath = Uri.decode(path);
        } else if (!path.contains("://")) {
            String bare = path.startsWith("./") ? path.substring(2) : path;
            int idx = bare.indexOf("peekpro_sources/");
            filePath = root + "/Yingshiche/peekpro_sources/" + Uri.decode(
                    idx >= 0 ? bare.substring(idx + "peekpro_sources/".length())
                            : bare.substring(bare.lastIndexOf('/') + 1));
        }
        if (filePath == null || !new File(filePath).isFile()) return api;
        return "file://" + filePath + query;
    }

    /**
     * NodeJS 源判定：api 是 node 本地服务的相对路径（/spider/{key}/{type}），
     * 由 app-mobile 的 NodeJsSpiderService 注入工厂；TV 端不注入，行为不变。
     */
    public static boolean isNodeJsSource(SourceBean sourceBean) {
        String api = sourceBean == null ? "" : sourceBean.getApi();
        return api.startsWith("/spider/") && !api.contains("://");
    }

    /** app-mobile 注入的 NodeSpider 工厂（core 不依赖 mobile，反向桥接） */
    public interface NodeSpiderFactory {
        Spider create(SourceBean sourceBean);
    }

    private volatile NodeSpiderFactory nodeSpiderFactory;

    public void setNodeSpiderFactory(NodeSpiderFactory factory) {
        this.nodeSpiderFactory = factory;
    }

    /**
     * app-mobile 注入的 VPM 模块引擎桥接（core 不依赖 mobile，反向桥接）。
     * 分发顺序：Node 源 → VPM 模块（supports→create，null 继续）→ 内置 js/py/jar。
     */
    public interface ModuleEngineBridge {
        /** 配置内容归一化，不接管返回 null。 */
        String normalizeConfig(String content, String sourceUrl);

        /** 按已启用模块顺序分发站源，不接管返回 null。 */
        Spider createSpider(SourceBean sourceBean);

        /** 配置切换时释放全部模块引擎实例。 */
        void clearEngines();

        /** 读取 vpm://模块ID/vod 独占配置内容，不可用返回 null。 */
        String loadModuleConfig(String apiUrl);

        /**
         * 本地流代理分发（CrawlerEngine.proxy）：protocol 为 do 参数，
         * 按已启用模块顺序询问，不接管返回 null，宿主继续原有 jar 链路。
         */
        default Object[] proxyLocal(String protocol, Map<String, String> param) {
            return null;
        }

        default SourceBean findModuleSource(String key) {
            return null;
        }

    }

    private Object[] proxyModule(String action, Map<String, String> param) {
        ModuleEngineBridge bridge = moduleEngineBridge;
        if (bridge == null || action == null) return null;
        // js/py/danmu 是宿主既有协议，不交给模块引擎抢占。
        if ("js".equals(action) || "py".equals(action) || "danmu".equals(action)) return null;
        try {
            return bridge.proxyLocal(action, param);
        } catch (Throwable th) {
            LOG.e("echo-proxy module error: " + th.getClass().getSimpleName());
            return null;
        }
    }

    private volatile ModuleEngineBridge moduleEngineBridge;
    public void setModuleEngineBridge(ModuleEngineBridge bridge) {
        this.moduleEngineBridge = bridge;
    }

    /** 注册/更新一个 VPM 模块账号站源（key 由调用方保证稳定唯一）。 */
    public synchronized void putModuleSource(SourceBean sourceBean) {
        if (sourceBean == null || sourceBean.getKey().isEmpty()) return;
        moduleSourceList.put(sourceBean.getKey(), sourceBean);
        searchSourceBeanList = new ArrayList<>();
    }

    public synchronized void removeModuleSource(String key) {
        if (moduleSourceList.remove(key) != null) searchSourceBeanList = new ArrayList<>();
        if (mHomeSource != null && mHomeSource.getKey().equals(key)) mHomeSource = null;
    }

    public synchronized void removeModuleSources(String keyPrefix) {
        boolean changed = moduleSourceList.keySet().removeIf(key -> key.startsWith(keyPrefix));
        if (changed) searchSourceBeanList = new ArrayList<>();
        if (mHomeSource != null && mHomeSource.getKey().startsWith(keyPrefix)) mHomeSource = null;
    }

    /**
     * 应用 node 服务的 /config（{video:{sites:[]}, read:{sites:[]}, ...}）。
     * 五组站点按 video/read/comic/music/pan 顺序合成一份列表并整体替换旧配置。
     */
    public int applyNodeConfig(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("node 配置为空");
        }
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject video = root.has("video") && root.get("video").isJsonObject()
                ? root.getAsJsonObject("video") : root;
        LinkedHashMap<String, JsonElement> merged = new LinkedHashMap<>();
        appendNodeSites(merged, video.get("sites"));
        appendNodeSites(merged, groupSites(root, "read"));
        appendNodeSites(merged, groupSites(root, "comic"));
        appendNodeSites(merged, groupSites(root, "music"));
        appendNodeSites(merged, groupSites(root, "pan"));
        if (merged.isEmpty()) {
            throw new IllegalStateException("接口返回 0 个站点");
        }
        JsonArray sites = new JsonArray();
        for (JsonElement element : merged.values()) {
            sites.add(element);
        }
        JsonObject normalized = new JsonObject();
        normalized.add("sites", sites);
        for (String key : new String[]{"parses", "flags", "logo", "spider", "wallpaper", "danmaku", "rules", "ads"}) {
            if (root.has(key)) {
                normalized.add(key, root.get(key));
            }
        }
        synchronized (this) {
            com.github.tvbox.osc.viewmodel.SourceViewModel.clearRuntimeCache();
            String selected = Hawk.get(HawkConfig.HOME_API, "");
            resetConfigData();
            parseJson("node://local", normalized.toString());
            // Match saved keys with or without the nodejs_ prefix.
            String selectedKey = selected.startsWith("nodejs_") ? selected.substring(7) : selected;
            for (SourceBean source : sourceBeanList.values()) {
                String key = source.getKey();
                if (!selectedKey.isEmpty() && selectedKey.equals(key.startsWith("nodejs_") ? key.substring(7) : key)) {
                    setSourceBean(source);
                    break;
                }
            }
            if (sourceBeanList.isEmpty()) {
                throw new IllegalStateException("接口站点配置不完整");
            }
            return sourceBeanList.size();
        }
    }

    private static JsonElement groupSites(JsonObject root, String group) {
        if (!root.has(group) || !root.get(group).isJsonObject()) {
            return null;
        }
        return root.getAsJsonObject(group).get("sites");
    }

    private static void appendNodeSites(LinkedHashMap<String, JsonElement> target, JsonElement sites) {
        if (sites == null || !sites.isJsonArray()) {
            return;
        }
        for (JsonElement element : sites.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();
            String key = obj.has("key") && obj.get("key").isJsonPrimitive()
                    ? obj.get("key").getAsString().trim() : "";
            if (key.isEmpty() || !obj.has("type") || !obj.has("api")) {
                continue;
            }
            if (!obj.get("type").isJsonPrimitive() || !obj.get("api").isJsonPrimitive()) {
                continue;
            }
            if (obj.has("hide") && obj.get("hide").isJsonPrimitive() && obj.get("hide").getAsInt() == 1) {
                // Hidden Node push handlers still serve the home push entry.
                SourceBean source = new SourceBean();
                source.setKey(key);
                source.setApi(obj.get("api").getAsString().trim());
                source.setPush(DefaultConfig.safeJsonInt(obj, "push", 0));
                if (!source.isPush()) continue;
            }
            target.put(key, obj);
        }
    }

    /** 切回普通接口时先摘掉 node 站点，避免加载失败时留着旧列表 */
    public void clearNodeSites() {
        synchronized (this) {
            com.github.tvbox.osc.viewmodel.SourceViewModel.clearRuntimeCache();
            sourceBeanList.values().removeIf(ApiConfig::isNodeJsSource);
            if (isNodeJsSource(mHomeSource)) {
                mHomeSource = null;
            }
        }
    }

    /** 按给定 key 顺序原地重排站点，并刷新搜索源缓存。 */
    public boolean reorderSources(List<String> orderedKeys) {
        if (orderedKeys == null || orderedKeys.isEmpty()) {
            return false;
        }
        synchronized (this) {
            if (sourceBeanList.size() <= 1) {
                return false;
            }
            LinkedHashMap<String, SourceBean> reordered = new LinkedHashMap<>(sourceBeanList.size());
            for (String key : orderedKeys) {
                SourceBean bean = sourceBeanList.get(key);
                if (bean != null && !reordered.containsKey(key)) {
                    reordered.put(key, bean);
                }
            }
            for (Map.Entry<String, SourceBean> entry : sourceBeanList.entrySet()) {
                if (!reordered.containsKey(entry.getKey())) {
                    reordered.put(entry.getKey(), entry.getValue());
                }
            }
            List<String> before = new ArrayList<>(sourceBeanList.keySet());
            List<String> after = new ArrayList<>(reordered.keySet());
            if (before.equals(after)) {
                return false;
            }
            sourceBeanList.clear();
            sourceBeanList.putAll(reordered);
            searchSourceBeanList = new ArrayList<>();
            return true;
        }
    }

    /**
     * 非聚合接口时自定义站源排序：只重排当前站源表里自定义源占的位置，
     * 当前接口自带站源的相对顺序不动；注入快照顺序同步更新，重启后仍是新顺序。
     */
    public boolean reorderInjectedSources(List<String> orderedKeys) {
        if (orderedKeys == null || orderedKeys.isEmpty()) {
            return false;
        }
        synchronized (this) {
            Set<String> wanted = new LinkedHashSet<>(orderedKeys);
            List<SourceBean> slots = new ArrayList<>();
            for (String key : orderedKeys) {
                SourceBean bean = sourceBeanList.get(key);
                if (bean != null && !slots.contains(bean)) slots.add(bean);
            }
            if (slots.size() <= 1) {
                return false;
            }
            LinkedHashMap<String, SourceBean> reordered = new LinkedHashMap<>(sourceBeanList.size());
            int next = 0;
            for (Map.Entry<String, SourceBean> entry : sourceBeanList.entrySet()) {
                if (wanted.contains(entry.getKey())) {
                    SourceBean bean = slots.get(next++);
                    reordered.put(bean.getKey(), bean);
                } else {
                    reordered.put(entry.getKey(), entry.getValue());
                }
            }
            boolean changed = !new ArrayList<>(sourceBeanList.keySet())
                    .equals(new ArrayList<>(reordered.keySet()));
            if (changed) {
                sourceBeanList.clear();
                sourceBeanList.putAll(reordered);
                searchSourceBeanList = new ArrayList<>();
            }
            List<SourceBean> snapshots = injectedSources();
            List<SourceBean> sorted = new ArrayList<>(snapshots.size());
            for (String key : orderedKeys) {
                for (SourceBean bean : snapshots) {
                    if (key.equals(bean.getKey()) && !sorted.contains(bean)) sorted.add(bean);
                }
            }
            for (SourceBean bean : snapshots) {
                if (!sorted.contains(bean)) sorted.add(bean);
            }
            if (!sorted.equals(snapshots)) saveInjectedSources(sorted);
            return changed;
        }
    }

    /** 从当前内存站点列表移除指定 key，并刷新搜索源缓存。 */
    public boolean removeSource(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        synchronized (this) {
            clearInjectedSource(key);
            SourceBean removed = sourceBeanList.remove(key);
            if (removed == null) {
                return false;
            }
            searchSourceBeanList = new ArrayList<>();
            if (mHomeSource != null && key.equals(mHomeSource.getKey())) {
                mHomeSource = null;
            }
            return true;
        }
    }

    /** 清空全部站点与当前首页站源（例如删除最后一个自定义站源且无其他接口时）。 */
    public void clearAllSources() {
        synchronized (this) {
            com.github.tvbox.osc.viewmodel.SourceViewModel.clearRuntimeCache();
            sourceBeanList.clear();
            searchSourceBeanList = new ArrayList<>();
            mHomeSource = null;
        }
    }

    public void warmSearchSpiders() {
        final ArrayList<SourceBean> sources = new ArrayList<>(sourceBeanList.values());
        final SourceBean home = getHomeSourceBean();
        final Set<String> sharedSpiderApis = new HashSet<>();
        Set<String> spiderApis = new HashSet<>();
        for (SourceBean source : sources) {
            if (source == null || source.getType() != 3) continue;
            String spiderApiKey = source.getJar() + "|" + source.getApi();
            if (!spiderApis.add(spiderApiKey)) sharedSpiderApis.add(spiderApiKey);
        }
        configLoadExecutor.execute(new Runnable() {
            @Override
            public void run() {
                LOG.i("echo-warm-spider start");
                int eligibleCount = 0;
                for (SourceBean source : sources) {
                    if (source == null || source.getType() != 3 || !source.isSearchable()) continue;
                    if (home != null && TextUtils.equals(home.getKey(), source.getKey())) continue;
                    // 同类 Spider 可能通过静态状态保存 ext，不能在后台预热时交替初始化。
                    if (sharedSpiderApis.contains(source.getJar() + "|" + source.getApi())) continue;
                    if (eligibleCount >= 10) break;
                    eligibleCount++;
                    String warmKey = source.getKey() + "|" + source.getApi() + "|" + source.getJar() + "|" + source.getExt();
                    synchronized (warmedSearchSpiderKeys) {
                        if (warmedSearchSpiderKeys.contains(warmKey)) continue;
                        warmedSearchSpiderKeys.add(warmKey);
                    }
                    try {
//                        LOG.i("echo-warm-spider load:" + warmKey);
                        getCSP(source);
                    } catch (Throwable th) {
                        LOG.e("echo-warm-search-spider-error " + source.getKey() + ":" + th.getMessage());
                    }
                }
            }
        });
    }

    public Spider getPyCSP(String url) {
        currentLivePyKey = MD5.string2MD5(url);
        currentLiveSpider = url;
        return pyLoader().getSpider(currentLivePyKey, url, "");
    }

    public Spider getJsCSP(String url) {
        currentLiveSpider = url;
        return jsLoader().getSpider(MD5.string2MD5(url), url, "", "");
    }

    public Spider getLiveCSP(String url) {
        return url.contains(".js") ? getJsCSP(url) : getPyCSP(url);
    }

    public void searchDanmuUi(String name, String episode, boolean longClick) {
        danmuSearchExecutor.execute(() -> {
            try {
                jarLoader().searchDanmuUi(name, episode, longClick);
            } catch (Throwable th) {
                LOG.e("ApiConfig searchDanmuUi error: " + th.getMessage());
                th.printStackTrace();
            }
        });
    }

    public boolean hasDanmuSearchUi() {
        return jarLoader().hasDanmuSearchUi();
    }

    public int getLiveConnectTimeoutSeconds() {
        return (Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1) + 1) * 5;
    }

    private boolean isLiveSpiderApi(String api) {
        return api.contains(".py") || api.contains(".js");
    }

    public Object[] proxyLocal(Map<String, String> param) {
        SourceBean source = getCurrentProxySource(param);
        String api = source.getSpiderApi();

        String siteKey = param.get("siteKey");
        String action = param.get("do");

        // 带 siteKey 的 py/js 请求按该站点自己的爬虫处理，直播的 do=py&siteKey=xx 不能落到点播爬虫上
        Object[] byKey = proxyBySiteKey(source, siteKey, param);
        if (byKey != null) return byKey;

        boolean isJs = "js".equals(action);
        boolean isPy = "py".equals(action);
        boolean isLive = Hawk.get(HawkConfig.PLAYER_IS_LIVE, false);
        boolean isApiJs = api.contains(".js");
        boolean isApiPy = api.contains(".py");

        boolean canUseType3 = !TextUtils.isEmpty(siteKey)
                && source.getType() == 3
                && !isJs
                && !isPy
                && !isLive
                && !isApiJs
                && !isApiPy;

        if (canUseType3) {
            try {
                Spider spider = getCSP(source);

                Object[] result = spider.proxy(param);
                if (result != null) return result;

                result = jarLoader().proxyInvoke(param);
                if (result != null) return result;

                result = proxyDirect(param);
                if (result != null) return result;

                // 模块引擎本地流代理（protocol=do），不接管保持原错误流程。
                return proxyModule(action, param);
            } catch (Throwable th) {
                LOG.e("echo-proxy siteKey error: " + th.getMessage());
                return null;
            }
        }

        if (isJs) {
            return jsLoader().proxyInvoke(param);
        }

        if (isLive) {
            String liveApi = currentLiveSpider != null ? currentLiveSpider : "";

            if (liveApi.contains(".py")) {
                return pyLoader().proxyInvoke(param, currentLivePyKey);
            }
            if (liveApi.contains(".js")) {
                return jsLoader().proxyInvoke(param);
            }
            return jarLoader().proxyInvoke(param);
        }

        if (isPy) {
            return pyLoader().proxyInvoke(param, getCurrentPyKey());
        }

        if (isApiPy) {
            return pyLoader().proxyInvoke(param, getCurrentPyKey());
        }

        Object[] moduleResult = proxyModule(action, param);
        if (moduleResult != null) return moduleResult;

        return jarLoader().proxyInvoke(param);
    }

    private Object[] proxyBySiteKey(SourceBean source, String siteKey, Map<String, String> param) {
        if (TextUtils.isEmpty(siteKey)) return null;
        String api = source != null && siteKey.equals(source.getKey()) ? source.getSpiderApi() : "";
        String ext = source != null ? source.getExt() : "";
        String jar = source != null ? source.getJar() : "";
        if (!isLiveSpiderApi(api)) {
            // 点播接口不是这份直播配置时，py/js 爬虫只在直播配置的站点里
            JsonObject live = liveSite(siteKey);
            if (live == null) return null;
            api = DefaultConfig.safeJsonString(live, "api", "");
            ext = DefaultConfig.safeJsonString(live, "ext", "");
            jar = DefaultConfig.safeJsonString(live, "jar", "");
        }
        if (!isLiveSpiderApi(api)) return null;
        try {
            if (api.contains(".py")) {
                pyLoader().setRecentPyKey(siteKey);
                currentLivePyKey = siteKey;
                currentLiveSpider = api;
                pyLoader().getSpider(siteKey, api, ext);
                return pyLoader().proxyInvoke(param, siteKey);
            }
            currentLiveSpider = api;
            jsLoader().getSpider(siteKey, api, ext, jar);
            return jsLoader().proxyInvoke(param);
        } catch (Throwable th) {
            LOG.e("echo-proxy siteKey spider: " + th.getMessage());
        }
        return null;
    }

    private Object[] proxyDirect(Map<String, String> param) {
        try {
            String url = param.get("url");
            if (TextUtils.isEmpty(url)) return null;
            url = URLDecoder.decode(url, "UTF-8");
            if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
            if (!DefaultConfig.isVideoFormat(url)) return null;
            if (url.contains(".m3u8")) {
                param.put("url", url);
                param.put("go", "live");
                param.put("type", "m3u8");
                return Proxy.itv(param);
            }
            return null;
        } catch (Throwable th) {
            LOG.e("echo-proxy direct fallback error: " + th.getMessage());
            return null;
        }
    }

    private SourceBean getCurrentProxySource(Map<String, String> param) {
        String siteKey = param.get("siteKey");
        if (TextUtils.isEmpty(siteKey)) {
            siteKey = currentPlaySourceKey;
            if (!TextUtils.isEmpty(siteKey)) param.put("siteKey", siteKey);
        }
        SourceBean sourceBean = TextUtils.isEmpty(siteKey) ? null : getSource(siteKey);
        return sourceBean == null ? ApiConfig.get().getHomeSourceBean() : sourceBean;
    }

    public void setCurrentPlaySourceKey(String sourceKey) {
        currentPlaySourceKey = sourceKey == null ? "" : sourceKey;
    }

    private String getCurrentPyKey() {
        SourceBean sourceBean = getCurrentProxySource(new HashMap<String, String>());
        if (sourceBean.getSpiderApi().contains(".py")) {
            if (!sourceBean.getKey().equals(currentPyKey)) {
                currentPyKey = sourceBean.getKey();
                pyLoader().getSpider(currentPyKey, sourceBean.getApi(), sourceBean.getExt());
                pyLoader().setRecentPyKey(currentPyKey);
            }
            return currentPyKey;
        }
        return currentPyKey;
    }

    public JSONObject jsonExt(String key, LinkedHashMap<String, String> jxs, String url) {
        return jarLoader().jsonExt(key, jxs, url);
    }

    public JSONObject jsonExtMix(String flag, String key, String name, LinkedHashMap<String, HashMap<String, String>> jxs, String url) {
        return jarLoader().jsonExtMix(flag, key, name, jxs, url);
    }

    public interface LoadConfigCallback {
        void success();

        void error(String msg);
        void notice(String msg);
    }

    public interface FastParseCallback {
        void success(boolean parse, String url, Map<String, String> header);

        void fail(int code, String msg);
    }


    // ===== 跨接口注入保留（所有站源，不只短剧）=====
    // 用户长按站源「注入保留」后，完整定义快照全局持久化；每次接口解析完把快照注入
    // 当前站源表，切接口/刷新/重启后仍在、能进详情选集播放。同 key 当前接口优先，
    // 注入源只补缺；取消注入删快照不复活。本地 py/js 在接口里加载时 api 已被换成本机
    // 文件服务器临时地址（http://127.0.0.1:端口/file/...），快照存 clan://localhost/相对
    // 路径，注入时换当前本机服务器地址（getAddress 拉起服务器、端口以当前为准），
    // 避免切接口清 Spider 缓存后按旧端口重载脚本失败（列表在、播放起不来）。
    private static final String INJECTED_SOURCES_KEY = "yingshiche_injected_sources_v1";
    private static final String INJECTED_EXCLUDED_KEY = "yingshiche_injected_excluded_v1";
    private static final Pattern LOCAL_FILE_URL = Pattern.compile(
            "^https?://(?:127\\.0\\.0\\.1|localhost|\\d{1,3}(?:\\.\\d{1,3}){3})(?::\\d+)?/file/(.+)$");

    private static String snapshotLocalPath(String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) return v;
        Matcher m = LOCAL_FILE_URL.matcher(v);
        if (m.matches()) return "clan://localhost/" + m.group(1);
        if (v.startsWith("file:///storage/emulated/0/")) {
            return "clan://localhost/" + v.substring("file:///storage/emulated/0/".length());
        }
        if (v.startsWith("file://")) {
            String rel = v.substring("file://".length());
            while (rel.startsWith("/")) rel = rel.substring(1);
            return "clan://localhost/" + rel;
        }
        String bare = v.startsWith("./") ? v.substring(2) : v;
        if (!bare.contains("://") && !bare.startsWith("/")
                && (bare.endsWith(".py") || bare.endsWith(".js"))) {
            int idx = bare.indexOf("peekpro_sources/");
            if (idx >= 0) {
                return "clan://localhost/Yingshiche/peekpro_sources/"
                        + bare.substring(idx + "peekpro_sources/".length());
            }
            return "clan://localhost/Yingshiche/peekpro_sources/"
                    + bare.substring(bare.lastIndexOf('/') + 1);
        }
        return v;
    }

    private static String runtimeLocalPath(String value) {
        String v = snapshotLocalPath(value);
        if (!v.startsWith("clan://localhost/")) return v;
        String address = "";
        try { address = ControlManager.get().getAddress(true); } catch (Throwable ignored) {}
        if (address == null || address.isEmpty()) return v;
        return address + "file/" + v.substring("clan://localhost/".length());
    }

    private static SourceBean copyInjectedSource(SourceBean source, boolean runtime) {
        SourceBean copy = new SourceBean();
        copy.setKey(source.getKey()); copy.setName(source.getName());
        copy.setApi(runtime ? runtimeLocalPath(source.getApi()) : snapshotLocalPath(source.getApi()));
        copy.setType(source.getType()); copy.setSearchable(source.isSearchable() ? 1 : 0);
        copy.setQuickSearch(source.isQuickSearch() ? 1 : 0); copy.setPush(source.isPush() ? 1 : 0); copy.setIndexs(source.getIndexs());
        copy.setChangeable(source.isChangeable() ? 1 : 0); copy.setFilterable(source.getFilterable());
        copy.setPlayerUrl(source.getPlayerUrl());
        copy.setExt(runtime ? runtimeLocalPath(source.getExt()) : snapshotLocalPath(source.getExt()));
        copy.setJar(runtime ? runtimeLocalPath(source.getJar()) : snapshotLocalPath(source.getJar()));
        copy.setCategories(source.getCategories() == null ? null : new ArrayList<>(source.getCategories()));
        copy.setPlayerType(source.getPlayerType()); copy.setTimeout(source.getTimeout());
        copy.setClickSelector(source.getClickSelector()); copy.setStyle(source.getStyle());
        copy.setCategory(source.getCategory()); copy.setGenre(source.getGenre());
        copy.setHide(source.getHide()); copy.setHeader(source.getHeader());
        return copy;
    }

    private List<SourceBean> injectedSources() {
        try {
            SourceBean[] arr = gson.fromJson(Hawk.get(INJECTED_SOURCES_KEY, "[]"), SourceBean[].class);
            List<SourceBean> list = new ArrayList<>();
            if (arr != null) {
                for (SourceBean bean : arr) {
                    if (bean != null && !bean.getKey().isEmpty() && !bean.getApi().isEmpty()) {
                        list.add(copyInjectedSource(bean, false));
                    }
                }
            }
            return list;
        } catch (Throwable ignored) {
            return new ArrayList<>();
        }
    }

    private void saveInjectedSources(List<SourceBean> list) {
        LinkedHashMap<String, SourceBean> merged = new LinkedHashMap<>();
        for (SourceBean bean : list) merged.put(bean.getKey(), copyInjectedSource(bean, false));
        Hawk.put(INJECTED_SOURCES_KEY, gson.toJson(new ArrayList<>(merged.values())));
    }

    private SourceBean injectedSource(String key) {
        if (key == null || key.isEmpty()) return null;
        for (SourceBean bean : injectedSources()) {
            if (key.equals(bean.getKey())) return bean;
        }
        return null;
    }

    private SourceBean runtimeInjectedSource(SourceBean source) {
        return copyInjectedSource(source, true);
    }

    public boolean isInjectedSource(String key) {
        return injectedSource(key) != null;
    }

    /** 注入快照完整定义（快照地址版，不拉起本机服务器）：短剧归类等需要认注入源 category/genre 时用，
     *  同 key 当前接口自带站源优先时站源表里是接口版、可能没带 category，快照里有。 */
    public List<SourceBean> getInjectedSources() {
        List<SourceBean> list = new ArrayList<>();
        for (SourceBean bean : injectedSources()) list.add(copyInjectedSource(bean, false));
        return list;
    }

    private java.util.Set<String> injectedExcludedKeys() {
        try {
            String[] arr = gson.fromJson(Hawk.get(INJECTED_EXCLUDED_KEY, "[]"), String[].class);
            java.util.Set<String> set = new LinkedHashSet<>();
            if (arr != null) for (String k : arr) if (k != null && !k.isEmpty()) set.add(k);
            return set;
        } catch (Throwable ignored) { return new LinkedHashSet<>(); }
    }

    private void saveInjectedExcludedKeys(java.util.Set<String> set) {
        Hawk.put(INJECTED_EXCLUDED_KEY, gson.toJson(new ArrayList<>(set)));
    }

    /** 注入保留：快照当前站源完整定义，之后所有接口都注入。手动注入清排除名单。 */
    public synchronized boolean injectSource(String key) {
        SourceBean source = key == null ? null : sourceBeanList.get(key);
        if (source == null) source = injectedSource(key);
        if (source == null || source.getApi().isEmpty()) return false;
        java.util.Set<String> excluded = injectedExcludedKeys();
        if (excluded.remove(key)) saveInjectedExcludedKeys(excluded);
        return injectSourceBean(source, false);
    }

    /**
     * 按完整定义注入（本地 py/js 自动注入走这里）：快照持久化并立即注入当前站源表，
     * 不用切接口。auto=true 时用户取消过注入的 key 不再自动复活。
     * 当前接口已有同 key 且不是注入副本时当前接口优先，不覆盖。
     */
    public synchronized boolean injectSourceBean(SourceBean source, boolean auto) {
        if (source == null || source.getKey().isEmpty() || source.getApi().isEmpty()) return false;
        if (auto && injectedExcludedKeys().contains(source.getKey())) return false;
        List<SourceBean> list = injectedSources();
        list.removeIf(bean -> source.getKey().equals(bean.getKey()));
        SourceBean snapshot = copyInjectedSource(source, false);
        list.add(snapshot);
        saveInjectedSources(list);
        SourceBean existing = sourceBeanList.get(source.getKey());
        boolean existingIsInjectedCopy = existing != null
                && (existing.getName().startsWith("[本地]")
                    || snapshotLocalPath(existing.getApi()).equals(snapshot.getApi()));
        if (existing == null || existingIsInjectedCopy) {
            sourceBeanList.put(source.getKey(), runtimeInjectedSource(snapshot));
            searchSourceBeanList = new ArrayList<>();
        }
        return true;
    }

    /**
     * 取消注入：删快照并记排除名单（本地脚本刷新自动注入也不会复活，手动再注入可恢复）；
     * 当前表里若是注入副本一并摘掉，当前接口自带的同 key 站源不受影响。
     */
    public synchronized boolean cancelInjectedSource(String key) {
        if (key == null || key.isEmpty()) return false;
        SourceBean snapshot = injectedSource(key);
        List<SourceBean> list = injectedSources();
        boolean removed = list.removeIf(bean -> key.equals(bean.getKey()));
        if (removed) saveInjectedSources(list);
        java.util.Set<String> excluded = injectedExcludedKeys();
        if (excluded.add(key)) saveInjectedExcludedKeys(excluded);
        SourceBean existing = sourceBeanList.get(key);
        if (existing != null && snapshot != null
                && (existing.getName().startsWith("[本地]")
                    || snapshotLocalPath(existing.getApi()).equals(snapshot.getApi()))) {
            sourceBeanList.remove(key);
            searchSourceBeanList = new ArrayList<>();
            if (mHomeSource != null && key.equals(mHomeSource.getKey())) mHomeSource = null;
        }
        return removed;
    }

    /** 删站源时清注入快照与排除名单，并摘掉运行时表里的注入副本（当前接口自带同 key 源不受影响）。 */
    public synchronized void clearInjectedSource(String key) {
        if (key == null || key.isEmpty()) return;
        SourceBean snapshot = injectedSource(key);
        List<SourceBean> list = injectedSources();
        if (list.removeIf(bean -> key.equals(bean.getKey()))) saveInjectedSources(list);
        java.util.Set<String> excluded = injectedExcludedKeys();
        if (excluded.remove(key)) saveInjectedExcludedKeys(excluded);
        SourceBean existing = sourceBeanList.get(key);
        if (existing != null && snapshot != null
                && (existing.getName().startsWith("[本地]")
                    || snapshotLocalPath(existing.getApi()).equals(snapshot.getApi()))) {
            sourceBeanList.remove(key);
            searchSourceBeanList = new ArrayList<>();
            if (mHomeSource != null && key.equals(mHomeSource.getKey())) mHomeSource = null;
        }
    }

    public synchronized boolean removeInjectedSource(String key) {
        return cancelInjectedSource(key);
    }

    /** 接口解析完注入快照源（同 key 当前接口优先，只补缺）。 */
    public synchronized void applyInjectedSources() {
        for (SourceBean bean : injectedSources()) {
            if (!sourceBeanList.containsKey(bean.getKey())) {
                sourceBeanList.put(bean.getKey(), runtimeInjectedSource(bean));
            }
        }
    }

    public SourceBean getSource(String key) {
        SourceBean moduleSource = moduleSourceList.get(key);
        if (moduleSource != null) return moduleSource;
        // ApiConfig can be constructed before Hawk is initialized by MobileApp.
        // Keep the VPM registration available even when the first lookup occurs early.
        try {
            if (moduleEngineBridge != null) {
                SourceBean registered = moduleEngineBridge.findModuleSource(key);
                if (registered != null) {
                    moduleSourceList.put(key, registered);
                    return registered;
                }
            }
        } catch (Throwable ignored) {
        }
        if (!sourceBeanList.containsKey(key)) {
            if ("push_agent".equals(key) || "push_fallback".equals(key)) {
                SourceBean sourceBean = new SourceBean();
                sourceBean.setKey(key);
                sourceBean.setName("push_fallback".equals(key) ? "直接播放 / 网页嗅探" : "推送");
                sourceBean.setType(-1);
                sourceBean.setPlayerType(-1);
                return sourceBean;
            }
            SourceBean injected = injectedSource(key);
            return injected == null ? null : runtimeInjectedSource(injected);
        }
        return sourceBeanList.get(key);
    }

    /** 保留配置顺序，隐藏站点也可能是接口专门提供的推送解析器。 */
    public List<SourceBean> getPushSourceBeanList() {
        List<SourceBean> sources = new ArrayList<>();
        for (SourceBean source : sourceBeanList.values()) {
            if (source.isPush()) sources.add(source);
        }
        return sources;
    }

    public SourceBean getPushSourceBean() {
        SourceBean legacy = sourceBeanList.get("push_agent");
        if (legacy != null) return legacy;
        List<SourceBean> sources = getPushSourceBeanList();
        return sources.isEmpty() ? getSource("push_agent") : sources.get(0);
    }

    public void setSourceBean(SourceBean sourceBean) {
        this.mHomeSource = sourceBean;
        Hawk.put(HawkConfig.HOME_API, sourceBean.getKey());
        String config = HistoryHelper.getApiUrl();
        if (config != null && !config.isEmpty()) {
            Hawk.put("api_home_" + MD5.string2MD5(config), sourceBean.getKey());
        }
    }

    public void setDefaultParse(ParseBean parseBean) {
        if (this.mDefaultParse != null)
            this.mDefaultParse.setDefault(false);
        this.mDefaultParse = parseBean;
        Hawk.put(HawkConfig.DEFAULT_PARSE, parseBean.getName());
        parseBean.setDefault(true);
    }

    public ParseBean getDefaultParse() {
        return mDefaultParse;
    }

    /** 模块源可在接口初始化前注册，不能据此判断接口是否已有站点。 */
    public boolean hasConfigSources() {
        return !sourceBeanList.isEmpty();
    }

    public List<SourceBean> getSourceBeanList() {
        return copySources();
    }
    public List<SourceBean> getSwitchSourceBeanList() {
        return copySources();
    }

    /**
     * 配置可能正在后台线程解析（冷启动读缓存、Node 接口合并站点），界面线程这时来拷贝
     * 会撞上 ConcurrentModificationException：撞上就重拷，几次都不行先给空表，解析完界面会再取。
     */
    private List<SourceBean> copySources() {
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                ArrayList<SourceBean> merged = new ArrayList<>(sourceBeanList.values());
                merged.addAll(moduleSourceList.values());
                return merged;
            } catch (java.util.ConcurrentModificationException | ArrayIndexOutOfBoundsException | NullPointerException ignored) {
                Thread.yield();
            }
        }
        return new ArrayList<>();
    }

    private List<SourceBean> searchSourceBeanList;
    public List<SourceBean> getSearchSourceBeanList() {
        if(searchSourceBeanList.isEmpty()){
            LOG.i("echo-第一次getSearchSourceBeanList");
            searchSourceBeanList = new ArrayList<>();
            for (SourceBean bean : sourceBeanList.values()) {
                if (bean.isSearchable()) {
                    searchSourceBeanList.add(bean);
                }
            }
            for (SourceBean bean : moduleSourceList.values()) {
                if (bean.isSearchable()) {
                    searchSourceBeanList.add(bean);
                }
            }
        }
        return searchSourceBeanList;
    }

    public List<ParseBean> getParseBeanList() {
        return parseBeanList;
    }

    public List<String> getVipParseFlags() {
        return vipParseFlags;
    }

    public SourceBean getHomeSourceBean() {
        return mHomeSource == null ? emptyHome : mHomeSource;
    }

    public List<LiveChannelGroup> getChannelGroupList() {
        return liveChannelGroupList;
    }

    /** 当前点播接口自带的 lives，没有返回 null */
    public JsonArray getConfigLives() {
        return configLives;
    }

    public List<IJKCode> getIjkCodes() {
        return ijkCodes;
    }

    public IJKCode getCurrentIJKCode() {
        String codeName = Hawk.get(HawkConfig.IJK_CODEC, "硬解码");
        return getIJKCodec(codeName);
    }

    public IJKCode getIJKCodec(String name) {
        for (IJKCode code : ijkCodes) {
            if (code.getName().equals(name))
                return code;
        }
        return ijkCodes.get(0);
    }

    String clanToAddress(String lanLink) {
        if (lanLink.startsWith("clan://localhost/")) {
            return lanLink.replace("clan://localhost/", ControlManager.get().getAddress(true) + "file/");
        } else {
            String link = lanLink.substring(7);
            int end = link.indexOf('/');
            return "http://" + link.substring(0, end) + "/file/" + link.substring(end + 1);
        }
    }

    String clanContentFix(String lanLink, String content) {
        String fix = lanLink.substring(0, lanLink.indexOf("/file/") + 6);
        return content.replace("clan://localhost/", fix).replace("file://", fix);
    }

    String fixContentPath(String url, String content) {
        if (content.contains("\"./") || content.contains("\"../")) {
            url=url.replace("file://","clan://localhost/");
            if(!url.startsWith("http") && !url.startsWith("clan://")){
                url = "http://" + url;
            }
            if(url.startsWith("clan://"))url=clanToAddress(url);
            content = content.replace("../", MediaUriResolver.resolve(url, "../"));
            content = content.replace("./", MediaUriResolver.resolve(url, "./"));
        }
        return content;
    }

    public Map<String,String> getMyHost() {
        return myHosts;
    }

    private void loadProxyRules(JsonObject infoJson) {
        if (!infoJson.has("proxy")) {
            OkGoHelper.setProxyList(null);
            return;
        }
        try {
            OkGoHelper.setProxyList(ProxyRule.arrayFrom(infoJson.get("proxy")));
        } catch (Throwable th) {
            th.printStackTrace();
            OkGoHelper.setProxyList(null);
        }
    }

    public void clearJarLoader()
    {
        if (jarLoader != null) jarLoader.clear();
    }

    private void addSuperParse()
    {
        ParseBean superPb = new ParseBean();
        superPb.setName("超级解析");
        superPb.setUrl("SuperParse");
        superPb.setExt("");
        superPb.setType(4);
        parseBeanList.add(0, superPb);
    }

    public void clearLoader(){
        if (jarLoader != null) jarLoader.clear();
        if (pyLoader != null) pyLoader.clear();
        if (jsLoader != null) jsLoader.clear();
        synchronized (warmedSearchSpiderKeys) {
            warmedSearchSpiderKeys.clear();
        }
    }

    public void clearSpiderCache() {
        currentPyKey = "";
        currentLivePyKey = "";
        currentLiveSpider = "";
        clearLoader();
    }
}
