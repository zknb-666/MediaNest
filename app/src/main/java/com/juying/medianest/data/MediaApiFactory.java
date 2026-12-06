package com.juying.medianest.data;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.data.api.HttpStack;
import com.juying.medianest.data.provider.fnos.FnNasApi;
import com.juying.medianest.data.provider.jellyfin.JellyfinApi;
import com.juying.medianest.domain.port.MediaApi;

/** 根据配置的 apiMode 选择飞牛或 Jellyfin 数据源。 */
public final class MediaApiFactory {

    public static MediaApi create(ServerConfig cfg) {
        if (cfg != null && "JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
            return new JellyfinApi();
        }
        return new FnNasApi();
    }

    /**
     * 统一服务器探测，顺序固定且互斥（命中即停，不重复标记）：
     * 1) 根路径自动跳转到 /v → 飞牛影视（fnos）；
     * 2) /v/ 直接可达且为飞牛影视页 → 飞牛影视（反代部署，根路径不跳转）；
     * 3) 否则 /System/Info/Public 可访问 → Jellyfin。
     * 都不匹配返回 null。
     */
    public static ConfigCodec.ServerInfo probe(String baseUrl) {
        if (baseUrl == null || baseUrl.length() == 0) {
            return null;
        }
        if (HttpStack.redirectsToV(baseUrl) || HttpStack.servesFnosVPage(baseUrl)) {
            ConfigCodec.ServerInfo server = new ConfigCodec.ServerInfo();
            server.baseUrl = baseUrl;
            server.port = NetUtil.portOf(baseUrl);
            server.method = "MANUAL";
            server.verified = true;
            server.signature = "fnos";
            return server;
        }
        return JellyfinApi.probe(baseUrl);
    }

    private MediaApiFactory() {
    }
}
