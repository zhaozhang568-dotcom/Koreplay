package com.github.tvbox.osc.bean;

import java.util.ArrayList;

public class SourceBean {
    private String key;
    private String name;
    private String api;
    private int type;   // 0 xml 1 json 3 Spider
    private int searchable; // 是否可搜索
    private int quickSearch; // 是否可以快速搜索
    private int push; // 接口声明的推送站点（传统 push_agent / Node push 无需显式声明）
    private int indexs; // 1 = 该源只用于搜索：首页点卡片直接跳搜索不进详情
    private int changeable = 1;
    private int filterable; // 是否可以站点选择
    private String playerUrl; // 站点解析Url
    private String ext; // 扩展数据
    private String jar; // 自定义jar
    private ArrayList<String> categories = null; // 分类&排序
    private int playerType; // 1 ijk 2 exo 10 mxplayer -1 以参数设置页面的为准
    private int timeout; // 站点播放信息获取超时，单位秒
    private String clickSelector; // 需要点击播放的嗅探站点selector   ddrk.me;#id
    private String style; // 展示风格
    private String category; // 内容归属，如 短剧 / shortdrama（与列表 categories 不同）
    private String genre; // 内容归属的另一种写法，如 shortdrama
    private int hide;
    private String header;

    private String safeString(String value) {
        return value == null ? "" : value;
    }

    public String getKey() {
        return safeString(key);
    }

    public void setKey(String key) {
        this.key = safeString(key);
    }

    public String getName() {
        return safeString(name);
    }

    public void setName(String name) {
        this.name = safeString(name);
    }

    public String getApi() {
        return safeString(api);
    }

    // 只有 T3 声明本地爬虫。T4 的 URL 即使含脚本文件名也只是远程接口。
    public String getSpiderApi() {
        return type == 3 ? getApi() : "";
    }

    public void setApi(String api) {
        this.api = safeString(api);
    }

    public void setPlayerUrl(String playerUrl) {
        this.playerUrl = safeString(playerUrl);
    }

    public String getPlayerUrl() {
        return safeString(playerUrl);
    }

    public int getType() {
        return type;
    }

    public void setType(int type) {
        this.type = type;
    }

    public boolean isSearchable() {
        return searchable != 0;
    }

    public void setSearchable(int searchable) {
        this.searchable = searchable;
    }

    public boolean isQuickSearch() {
        return quickSearch != 0;
    }

    public void setQuickSearch(int quickSearch) {
        this.quickSearch = quickSearch;
    }

    public boolean isPush() {
        return push == 1 || "push_agent".equals(getKey())
                || (getApi().startsWith("/spider/")
                    && ("nodejs_push".equals(getKey()) || "nodejs_push_agent".equals(getKey())));
    }

    public void setPush(int push) {
        this.push = push;
    }

    public int getIndexs() { return indexs; }

    public void setIndexs(int indexs) { this.indexs = indexs; }

    public boolean isChangeable() {
        return changeable != 0;
    }

    public void setChangeable(int changeable) {
        this.changeable = changeable;
    }

    public int getFilterable() {
        return filterable;
    }

    public void setFilterable(int filterable) {
        this.filterable = filterable;
    }

    public String getExt() {
        return safeString(ext);
    }

    public void setExt(String ext) {
        this.ext = safeString(ext);
    }

    public ArrayList<String> getCategories() {
        return categories;
    }

    public void setCategories(ArrayList<String> categories) {
        this.categories = categories;
    }

    public String getJar() {
        return safeString(jar);
    }

    public void setJar(String jar) {
        this.jar = safeString(jar);
    }

    public int getPlayerType() { return playerType; }

    public void setPlayerType(int playerType) { this.playerType = playerType; }

    public int getTimeout() { return timeout; }

    public void setTimeout(int timeout) { this.timeout = timeout; }

    public int getPlayTimeoutSeconds() {
        return timeout > 0 ? Math.max(5, Math.min(60, timeout)) : 15;
    }

    public String getClickSelector() { return safeString(clickSelector); }

    public void setClickSelector(String clickSelector) { this.clickSelector = safeString(clickSelector); }


    public String getStyle() { return safeString(style); }

    public void setStyle(String style) { this.style = safeString(style); }

    public String getCategory() { return safeString(category); }
    public void setCategory(String category) { this.category = safeString(category); }
    public String getGenre() { return safeString(genre); }
    public void setGenre(String genre) { this.genre = safeString(genre); }
    public int getHide() { return hide; }
    public void setHide(int hide) { this.hide = hide; }
    public String getHeader() { return safeString(header); }
    public void setHeader(String header) { this.header = safeString(header); }
}
