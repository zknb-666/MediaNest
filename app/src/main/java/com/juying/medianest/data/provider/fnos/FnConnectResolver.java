package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.data.api.HttpStack;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FN Connect（飞牛官方远程访问）的 FN ID 解析。
 *
 * 机制逆向自 fnos.net 官方前端（2026-12-06 实测通过）：
 *   POST https://fnos.net/api/v1/fn/con     body {"fnId":...}
 *   双签名头：
 *     authx   = nonce=<6位>&timestamp=<毫秒>&sign=<md5>
 *               sign = md5( PREFIX _ url _ nonce _ timestamp _ md5(body) _ APIKEY )
 *               —— 与飞牛影视 /v/api/v1 的 authx 同构，只是常量不同；
 *     fn-sign = sha256( "trim_connect`<fnId>`<毫秒时间戳>`anna" )
 *   code==0 时 data.fn[] 即中继地址（形如 "zknb666.5ddd.com:443"），
 *   备选 data.ddns、data.publicIpv4 + data.port.httpsPort。
 *
 * 签名常量来自 fnos.net 前端 JS，属云端服务接口，随官方前端升级可能变化；
 * 失效时表现为 code=5000 invalid sign 或 HTTP 非 200，改常量即可。
 */
public final class FnConnectResolver {

    private static final String API_URL = "https://fnos.net/api/v1/fn/con";
    private static final String URL_PATH = "/api/v1/fn/con";
    private static final String AUTHX_PREFIX = "NDzZTVxnRKP8Z0jXg1VAMonaG8akvh";
    private static final String AUTHX_API_KEY = "zIGtkc3dqZnJpd29qZXJqa2w7c";
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private FnConnectResolver() {
    }

    /**
     * 判定输入是否为 FN ID：不含点（IP/域名都含点）且为 3~32 位
     * 字母数字（FN ID 实测形态如 zknb666）。
     */
    public static boolean looksLikeFnId(String input) {
        if (input == null) {
            return false;
        }
        String s = input.trim();
        if (s.length() < 3 || s.length() > 32) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * 把 FN ID 解析成可直接连接的 baseUrl（https 优先）。
     * 优先级：fn[] 中继地址 > ddns > publicIpv4 + httpsPort。
     *
     * @throws FnException 网络/服务端错误或该 FN ID 无可用远程地址
     */
    public static String resolve(String fnId) throws FnException {
        if (fnId == null || fnId.trim().length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "FN ID 为空");
        }
        String id = fnId.trim();
        Map<String, Object> bodyMap = new LinkedHashMap<String, Object>();
        bodyMap.put("fnId", id);
        String body = Json.stringify(bodyMap);

        long ts = System.currentTimeMillis();
        String nonce = String.valueOf(100000L + (long) (Math.random() * 900000L));
        String signRaw = AUTHX_PREFIX + "_" + URL_PATH + "_" + nonce + "_" + ts
                + "_" + md5(body) + "_" + AUTHX_API_KEY;
        String authx = "nonce=" + nonce + "&timestamp=" + ts + "&sign=" + md5(signRaw);
        // fn-sign 的 timestamp 独立生成（与官方前端 fetchNasList 行为一致）
        String fnSign = sha256("trim_connect`" + id + "`" + System.currentTimeMillis() + "`anna");

        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/json");
        headers.put("authx", authx);
        headers.put("fn-sign", fnSign);

        HttpStack.Response r = HttpStack.request("POST", API_URL, headers, body, 8000, 12000);
        if (!r.ok()) {
            throw new FnException(FailureReason.SERVER_ERROR,
                    "FN Connect 服务返回 HTTP " + r.status);
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(r.body);
        } catch (RuntimeException ex) {
            throw new FnException(FailureReason.SERVER_ERROR, "FN Connect 响应不是有效 JSON");
        }
        int code = Json.integer(root, "code", -1);
        if (code != 0) {
            throw new FnException(FailureReason.SERVER_ERROR,
                    "FN ID 解析失败：" + Json.str(root, "msg", "code " + code));
        }
        Map<String, Object> data = Json.map(root.get("data"));

        // 1) fn[]：官方中继地址（host:port），最稳，不受用户家宽环境限制
        List<Object> relays = Json.list(data.get("fn"));
        for (int i = 0; i < relays.size(); i++) {
            String addr = String.valueOf(relays.get(i));
            if (addr.length() > 0) {
                return httpsUrl(addr);
            }
        }
        // 2) ddns
        String ddns = Json.str(data, "ddns", "");
        if (ddns.length() > 0) {
            return httpsUrl(ddns);
        }
        // 3) 公网 IP + https 端口
        List<Object> ips = Json.list(data.get("publicIpv4"));
        Map<String, Object> port = Json.map(data.get("port"));
        int httpsPort = Json.integer(port, "httpsPort", 5667);
        for (int i = 0; i < ips.size(); i++) {
            String ip = String.valueOf(ips.get(i));
            if (ip.length() > 0) {
                return httpsPort == 443
                        ? "https://" + ip
                        : "https://" + ip + ":" + httpsPort;
            }
        }
        throw new FnException(FailureReason.SERVER_ERROR,
                "该 FN ID 未开启远程访问或没有可用地址");
    }

    /** "host:443" -> https://host；"host:port" -> https://host:port；无端口补 443。 */
    private static String httpsUrl(String addr) {
        String s = addr.trim();
        if (s.startsWith("https://")) {
            return s;
        }
        if (s.startsWith("http://")) {
            return "https://" + s.substring("http://".length());
        }
        int colon = s.lastIndexOf(':');
        if (colon < 0) {
            return "https://" + s;
        }
        if ("443".equals(s.substring(colon + 1))) {
            return "https://" + s.substring(0, colon);
        }
        return "https://" + s;
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            return hex(md.digest(s.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            return "00000000000000000000000000000000";
        }
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(s.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            return "";
        }
    }

    private static String hex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (int i = 0; i < digest.length; i++) {
            String h = Integer.toHexString(digest[i] & 0xff);
            if (h.length() == 1) {
                sb.append('0');
            }
            sb.append(h);
        }
        return sb.toString();
    }
}
