package com.github.tvbox.osc.util;

import com.orhanobut.hawk.Hawk;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public class HistoryHelper {
    private static final Integer[] hisNumArray = {30,50,100};
    private static final String API_LINE_SPLIT = "\t";

    public static String getHistoryNumName(int index){
        Integer value = getHisNum(index);
        return value + "条";
    }

    public static int getHisNum(int index){
        Integer value = null;
        if(index>=0 && index < hisNumArray.length){
            value = hisNumArray[index];
        }else{
            value = hisNumArray[0];
        }
        return value;
    }

    public static void setSearchHistory(String title){
        // 读取历史记录
        ArrayList<String> history = Hawk.get(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
        history.remove(title);
        history.add(0, title);
        // 保证最多只保留 30 条，超过的就删除最后一条
        if (history.size() > 30) {
            history.remove(history.size() - 1);
        }
        Hawk.put(HawkConfig.SEARCH_HISTORY, history);
    }

    public static void clearSearchHistory(){
        Hawk.put(HawkConfig.SEARCH_HISTORY, new ArrayList<String>());
    }

    /** 直播链接落盘加密（全部直播源），读取解密；旧明文/误存密文均可读。 */
    public static String getLiveApiUrl() {
        return ApiLinkCrypto.decryptSecret(Hawk.get(HawkConfig.LIVE_API_URL, ""));
    }

    public static void putLiveApiUrl(String url) {
        Hawk.put(HawkConfig.LIVE_API_URL, ApiLinkCrypto.encryptSecret(url == null ? "" : url));
    }

    public static void setLiveApiHistory(String value){
        if (value == null || value.isEmpty()) return;
        String plain = ApiLinkCrypto.decryptSecret(value);
        ArrayList<String> history = Hawk.get(HawkConfig.LIVE_API_HISTORY, new ArrayList<String>());
        history.removeIf(h -> ApiLinkCrypto.decryptSecret(h).equals(plain));
        history.add(0, ApiLinkCrypto.encryptSecret(plain));
        if (history.size() > 30) {
            history.remove(30);
        }
        Hawk.put(HawkConfig.LIVE_API_HISTORY, history);
    }

    public static ArrayList<String> getLiveApiHistory() {
        ArrayList<String> raw = Hawk.get(HawkConfig.LIVE_API_HISTORY, new ArrayList<String>());
        ArrayList<String> out = new ArrayList<>();
        for (String h : raw) {
            String plain = ApiLinkCrypto.decryptSecret(h);
            if (!plain.isEmpty() && !out.contains(plain)) out.add(plain);
        }
        return out;
    }

    /** 当前接口链接：敏感链接落盘加密，读取解密（旧明文兼容）。 */
    public static String getApiUrl() {
        return ApiLinkCrypto.decryptFromStorage(Hawk.get(HawkConfig.API_URL, ""));
    }

    public static void putApiUrl(String url) {
        Hawk.put(HawkConfig.API_URL, ApiLinkCrypto.encryptForStorage(url == null ? "" : url));
    }

    public static void setApiHistory(String value){
        ArrayList<String> history = Hawk.get(HawkConfig.API_HISTORY, new ArrayList<String>());
        history.removeIf(h -> ApiLinkCrypto.decryptFromStorage(h).equals(value));
        history.add(0, ApiLinkCrypto.encryptForStorage(value));
        if (history.size() > 30) {
            history.remove(30);
        }
        Hawk.put(HawkConfig.API_HISTORY, history);
    }

    public static String buildApiLine(String name, String url) {
        String lineName = name == null ? "" : name.trim();
        String lineUrl = url == null ? "" : url.trim();
        if (lineName.isEmpty()) {
            lineName = lineUrl;
        }
        return lineName + API_LINE_SPLIT + ApiLinkCrypto.encryptForStorage(lineUrl);
    }

    public static String getApiLineName(String value) {
        if (value == null) return "";
        int splitIndex = value.indexOf(API_LINE_SPLIT);
        String name = splitIndex >= 0 ? value.substring(0, splitIndex) : value;
        return name.trim();
    }

    public static String getApiLineUrl(String value) {
        if (value == null) return "";
        int splitIndex = value.indexOf(API_LINE_SPLIT);
        String url = splitIndex >= 0 ? value.substring(splitIndex + API_LINE_SPLIT.length()) : value;
        return ApiLinkCrypto.decryptFromStorage(url.trim());
    }

    /** Importing a collection must not erase manually saved or previously imported interfaces. */
    public static ArrayList<String> mergeApiLines(List<String> saved, List<String> imported) {
        LinkedHashMap<String, String> lines = new LinkedHashMap<>();
        for (List<String> group : java.util.Arrays.asList(saved, imported)) {
            for (String line : group) {
                String url = getApiLineUrl(line);
                if (!url.isEmpty() && !lines.containsKey(url)) lines.put(url, line);
            }
        }
        return new ArrayList<>(lines.values());
    }

    public static boolean isApiLineUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String trimUrl = url.trim();
        ArrayList<String> apiLines = Hawk.get(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        for (String apiLine : apiLines) {
            if (trimUrl.equals(getApiLineUrl(apiLine))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isApiLineSource(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String source = ApiLinkCrypto.decryptFromStorage(Hawk.get(HawkConfig.API_LINE_SOURCE, ""));
        return url.trim().equals(source);
    }

    public static boolean isApiLineHistory(String url) {
        return isApiLineSource(url) || isApiLineUrl(url);
    }

    public static void clearApiLineList() {
        Hawk.put(HawkConfig.API_LINE_LIST, new ArrayList<String>());
        Hawk.put(HawkConfig.API_LINE_SOURCE, "");
    }
}
