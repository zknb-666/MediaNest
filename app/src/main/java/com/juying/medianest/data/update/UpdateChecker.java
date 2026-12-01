package com.juying.medianest.data.update;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Json;
import com.juying.medianest.core.util.Version;
import com.juying.medianest.data.api.HttpStack;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 通过 GitHub Releases API 检查应用更新。
 *
 * 只读取 latest release：约定发布流程按 tag 上传 APK，tag 形如 {@code v1.2.3}。
 * 仓库公开时无需 token；GitHub 对匿名请求有限流，失败时按普通网络错误提示。
 */
public final class UpdateChecker {

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;

    /** 一次发布的可安装信息。 */
    public static final class Release implements Serializable {
        private static final long serialVersionUID = 1L;

        public final String version;
        public final String name;
        public final String notes;
        public final String apkUrl;
        public final String apkApiUrl;
        public final long apkSize;

        Release(String version, String name, String notes, String apkUrl, String apkApiUrl,
                long apkSize) {
            this.version = version;
            this.name = name;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.apkApiUrl = apkApiUrl;
            this.apkSize = apkSize;
        }

        public boolean isNewerThan(String currentVersion) {
            return Version.compare(version, currentVersion) > 0;
        }
    }

    private UpdateChecker() {
    }

    public static Release latest(String repo) throws FnException {
        return latest(repo, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
    }

    public static Release latest(String repo, int connectMs, int readMs) throws FnException {
        if (repo == null || repo.length() == 0) {
            throw new FnException(FailureReason.SERVER_ERROR, "未配置 GitHub 仓库");
        }
        String url = "https://api.github.com/repos/" + repo + "/releases/latest";
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Accept", "application/vnd.github+json");

        HttpStack.Response response;
        try {
            response = HttpStack.request("GET", url, headers, null, connectMs, readMs);
        } catch (FnException ex) {
            // 更新检查的目标是 GitHub 而非 NAS，沿用 NAS 的失败归类会误导用户
            if (ex.reason == FailureReason.CONNECTION_FAILED
                    || ex.reason == FailureReason.DNS_FAILED
                    || ex.reason == FailureReason.TIMEOUT) {
                throw new FnException(FailureReason.UPDATE_FAILED, ex.detail, 0, 0, ex);
            }
            throw ex;
        }
        if (!response.ok()) {
            if (response.status == 404) {
                throw new FnException(FailureReason.SERVER_ERROR, "仓库暂无已发布的版本");
            }
            if (response.status == 403) {
                throw new FnException(FailureReason.SERVER_ERROR, "GitHub API 访问受限，请稍后再试");
            }
            throw new FnException(FailureReason.SERVER_ERROR,
                    "GitHub 返回 HTTP " + response.status);
        }

        Map<String, Object> root;
        try {
            root = Json.parseObject(response.body);
        } catch (RuntimeException ex) {
            throw new FnException(FailureReason.SERVER_ERROR, "发布信息解析失败");
        }

        String tag = Json.str(root, "tag_name", "");
        String version = Version.normalize(tag);
        if (version.length() == 0) {
            throw new FnException(FailureReason.SERVER_ERROR, "发布 tag 不是合法版本号：" + tag);
        }

        String name = Json.str(root, "name", "v" + version);
        String notes = sanitizeNotes(Json.str(root, "body", ""));
        String apkUrl = "";
        String apkApiUrl = "";
        long apkSize = 0;

        List<Object> assets = Json.list(root.get("assets"));
        for (int i = 0; i < assets.size(); i++) {
            Map<String, Object> asset = Json.map(assets.get(i));
            String fileName = Json.str(asset, "name", "").toLowerCase(Locale.US);
            if (!fileName.endsWith(".apk")) {
                continue;
            }
            String downloadUrl = Json.str(asset, "browser_download_url", "");
            if (downloadUrl.length() > 0) {
                apkUrl = downloadUrl;
                // github.com 在部分网络下不可达，API 资产端点走同样的 CDN 却能稳定连上
                long assetId = Json.longer(asset, "id", 0);
                if (assetId > 0) {
                    apkApiUrl = "https://api.github.com/repos/" + repo
                            + "/releases/assets/" + assetId;
                }
                apkSize = Json.longer(asset, "size", 0);
                break;
            }
        }
        if (apkUrl.length() == 0) {
            throw new FnException(FailureReason.SERVER_ERROR, "该版本没有上传 APK");
        }
        return new Release(version, name, notes, apkUrl, apkApiUrl, apkSize);
    }

    static String sanitizeNotes(String notes) {
        if (notes == null || notes.length() == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        String[] lines = notes.replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("#")
                    || trimmed.startsWith("**Full Changelog**")
                    || trimmed.startsWith("Full Changelog")) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(line);
        }
        return out.toString().trim();
    }
}