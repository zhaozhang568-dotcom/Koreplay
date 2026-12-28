/* 清单处理器的纯匹配规则。内置类型的别名共享独占槽位，自定义类型按明确程度匹配。 */
package com.github.tvbox.osc.mobile.plugins.vpm;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ContentRule {
    static final Set<String> BUILTIN = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("video", "music", "novel", "pics", "short", "article")));

    public final String module, id, route;
    public final Set<String> types, tags, extensions, mimeTypes;
    public final boolean hostMusic;

    public ContentRule(String module, String id, String route, Set<String> types, Set<String> tags,
                       Set<String> extensions, Set<String> mimeTypes, boolean hostMusic) {
        this.module = module;
        this.id = id;
        this.route = route;
        this.types = new HashSet<>(types);
        this.types.add(key(id));
        this.tags = tags;
        this.extensions = extensions;
        this.mimeTypes = mimeTypes;
        this.hostMusic = hostMusic;
        if (hostMusic && (this.types.stream().anyMatch(t -> BUILTIN.contains(t) && !t.equals("music"))
                || !this.types.contains("music"))) throw new IllegalArgumentException("宿主音乐模式必须声明 music");
    }

    public String module() { return module; }
    public String id() { return id; }
    public String route() { return route; }
    public Set<String> types() { return types; }
    public Set<String> tags() { return tags; }
    public Set<String> extensions() { return extensions; }
    public Set<String> mimeTypes() { return mimeTypes; }
    public boolean hostMusic() { return hostMusic; }

    static String key(String value) {
        String s = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1);
        switch (s) {
            case "听": case "聽": case "audio": case "mp3": return "music";
            case "书": case "書": case "说": case "說": return "novel";
            case "画": case "畫": case "图": case "圖": case "manga": return "pics";
            case "短": return "short";
            case "文": return "article";
            case "视频": return "video";
            default: return s;
        }
    }

    Set<String> exclusive() {
        Set<String> slots = new HashSet<>(types);
        for (String tag : tags) slots.add(key(tag));
        slots.retainAll(BUILTIN);
        return slots;
    }

    static String conflict(List<ContentRule> a, List<ContentRule> b) {
        for (ContentRule first : a) for (ContentRule other : b) {
            Set<String> overlap = first.exclusive();
            overlap.retainAll(other.exclusive());
            if (!overlap.isEmpty()) return overlap.iterator().next();
        }
        return "";
    }

    static ContentRule match(List<ContentRule> rules, String player, String labels, String url, String mime) {
        String type = key(player);
        String path = url == null ? "" : url.split("[?#]", 2)[0].toLowerCase(Locale.ROOT);
        String suffix = path.substring(path.lastIndexOf('.') + 1);
        String text = labels == null ? "" : labels.toLowerCase(Locale.ROOT);
        String format = mime == null ? "" : mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        ContentRule best = null;
        int score = 0;
        for (ContentRule rule : rules) {
            int rank = 0;
            if (!type.isEmpty()) {
                if (type.equalsIgnoreCase(rule.module + ":" + rule.id)) return rule;
                if (type.indexOf(':') >= 0) continue;
                if (type.equals(key(rule.id))) rank = 5;
                else if (rule.types.contains(type)) rank = 4;
            } else {
                for (String tag : rule.tags) if (text.contains("[" + tag + "]")) rank = 3;
                if (rank == 0 && rule.mimeTypes.contains(format)) rank = 2;
                if (rank == 0 && path.contains(".") && rule.extensions.contains(suffix)) rank = 1;
            }
            if (rank > score || (rank == score && best != null && rule.module.compareTo(best.module) < 0)) {
                best = rule;
                score = rank;
            }
        }
        return best;
    }
}
