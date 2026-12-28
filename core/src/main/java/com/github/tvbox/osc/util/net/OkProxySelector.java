package com.github.tvbox.osc.util.net;

import com.github.tvbox.osc.bean.ProxyRule;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 宿主统一代理选择器：配置里的 proxy 规则优先，未命中的请求再看
 * VPM 模块内部代理（回环端口），都没有时回退系统选择器。
 * 模块代理只由宿主在模块内核确认可用后接入，停用/断开即撤销；
 * 回环与局域网地址永不进入模块代理，避免自环与内网误伤。
 */
public class OkProxySelector extends ProxySelector {

    private final List<ProxyRule> proxy;
    private final ProxySelector system;

    /** 模块内部代理快照（端口 + 绕过域名），null 表示未接入。 */
    private volatile ModuleProxy moduleProxy;

    private static final class ModuleProxy {
        final int port;
        final Set<String> bypass;

        ModuleProxy(int port, Set<String> bypass) {
            this.port = port;
            this.bypass = bypass;
        }
    }

    public OkProxySelector() {
        proxy = new CopyOnWriteArrayList<>();
        system = ProxySelector.getDefault();
    }

    public synchronized void addAll(List<ProxyRule> items) {
        if (items == null || items.isEmpty()) return;
        for (ProxyRule item : items) {
            if (item != null) item.init();
        }
        proxy.addAll(items);
        Collections.sort(proxy);
    }

    public synchronized void clear() {
        proxy.clear();
    }

    public List<ProxyRule> getProxy() {
        return proxy;
    }

    /** 接入模块内部代理（仅回环 HTTP 代理）；bypass 为绕过域名集合。 */
    public void setModuleProxy(int port, Set<String> bypass) {
        Set<String> normalized = new HashSet<>();
        if (bypass != null) {
            for (String item : bypass) {
                if (item == null) continue;
                String value = item.trim().toLowerCase(Locale.ROOT);
                if (value.startsWith("*.")) value = value.substring(2);
                if (value.startsWith(".")) value = value.substring(1);
                if (!value.isEmpty()) normalized.add(value);
            }
        }
        moduleProxy = port > 0 && port <= 65535 ? new ModuleProxy(port, normalized) : null;
    }

    public void clearModuleProxy() {
        moduleProxy = null;
    }

    public boolean hasModuleProxy() {
        return moduleProxy != null;
    }

    private List<java.net.Proxy> fallback(URI uri) {
        if (system != null && uri != null) return system.select(uri);
        List<java.net.Proxy> result = new ArrayList<>();
        result.add(java.net.Proxy.NO_PROXY);
        return result;
    }

    private List<java.net.Proxy> noProxy() {
        List<java.net.Proxy> result = new ArrayList<>();
        result.add(java.net.Proxy.NO_PROXY);
        return result;
    }

    @Override
    public List<java.net.Proxy> select(URI uri) {
        if (uri == null || uri.getHost() == null) return fallback(uri);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        boolean loopback = "127.0.0.1".equals(host) || "::1".equals(host)
                || "localhost".equals(host) || host.endsWith(".localhost");
        ModuleProxy module = moduleProxy;
        // 模块代理在场时回环必须直连，否则本地服务请求会绕回内核自环。
        if (loopback) return module != null ? noProxy() : fallback(uri);
        for (ProxyRule item : proxy) {
            for (String rule : item.getHosts()) {
                if (rule == null) continue;
                if (containOrMatch(host, rule)) {
                    List<java.net.Proxy> proxies = item.getProxies();
                    return proxies.isEmpty() ? fallback(uri) : proxies;
                }
            }
        }
        if (module != null && !bypassesModuleProxy(host, module.bypass)) {
            List<java.net.Proxy> result = new ArrayList<>();
            result.add(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                    InetSocketAddress.createUnresolved("127.0.0.1", module.port)));
            return result;
        }
        return fallback(uri);
    }

    private boolean bypassesModuleProxy(String host, Set<String> bypass) {
        // 无点主机名与 .local 多为局域网设备，私网 IP 直连。
        if (!host.contains(".") || host.endsWith(".local")) return true;
        if (isPrivateIp(host)) return true;
        for (String rule : bypass) {
            if (host.equals(rule) || host.endsWith("." + rule)) return true;
        }
        return false;
    }

    private boolean isPrivateIp(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                octets[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return false;
            }
            if (octets[i] < 0 || octets[i] > 255) return false;
        }
        return octets[0] == 10
                || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                || (octets[0] == 192 && octets[1] == 168)
                || (octets[0] == 169 && octets[1] == 254)
                || octets[0] == 0;
    }

    @Override
    public void connectFailed(URI uri, SocketAddress socketAddress, IOException e) {
        if (system != null) system.connectFailed(uri, socketAddress, e);
    }

    private boolean containOrMatch(String text, String rule) {
        try {
            return text.contains(rule) || text.matches(rule);
        } catch (Throwable th) {
            return false;
        }
    }
}
