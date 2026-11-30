package com.juying.medianest.core.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Sensitive {
    private static final String REDACTED = "[REDACTED]";
    private static final String HOST = "[HOST]";
    private static final Pattern URL = Pattern.compile(
            "(?i)\\bhttps?://[^\\s<>\"'\\),;]+");
    private static final Pattern SENSITIVE_ASSIGNMENT = Pattern.compile(
            "(?i)(authorization|authx|api[_-]?key|x-emby-token|access[_-]?token|token|password|cookie|set-cookie)"
                    + "([\\s\"'=:\\[]+)([^\\s,;&\"'\\]]+)");
    private static final Pattern SENSITIVE_QUERY = Pattern.compile(
            "(?i)([?&](?:authorization|authx|api[_-]?key|x-emby-token|access[_-]?token|token|password|cookie)=)"
                    + "[^&#\\s;]+");
    // A header value includes folded continuation lines. Stopping at ',' or ';'
    // leaks later Cookie fields and Digest/Authorization parameters.
    private static final Pattern SENSITIVE_HEADER = Pattern.compile(
            "(?i)((?<![\\w?&=-])[\"']?\\b(?:authorization|proxy-authorization|cookie|set-cookie|authx|"
                    + "x-emby-token|access[_-]?token|api[_-]?key)\\b[\"']?\\s*[:=]\\s*)"
                    + "(?:\"(?:\\\\.|[^\"\\\\\\r\\n])*\"|'(?:\\\\.|[^'\\\\\\r\\n])*'"
                    + "|[^\\r\\n]*(?:\\r?\\n[ \\t]+[^\\r\\n]*)*)");
    private static final Pattern IPV4 = Pattern.compile(
            "(?<![\\w.])((?:\\d{1,3}\\.){3}\\d{1,3})(:\\d{1,5})?(?![\\w.])");
    private static final Pattern IPV6_BRACKETED = Pattern.compile(
            "(?i)(?<![\\w:])\\[([0-9a-f:.]+)(%[0-9a-z_.-]+)?\\](:\\d{1,5})?");
    private static final Pattern IPV6 = Pattern.compile(
            "(?i)(?<![\\w:])(?=[0-9a-f:.]*:[0-9a-f:.]*:)[0-9a-f:.]+(?![\\w:])");
    private static final Pattern INTERNAL_HOSTNAME = Pattern.compile(
            "(?i)\\b(?:[a-z0-9-]+\\.)+(?:local|localdomain|internal|lan|home)\\b");

    private Sensitive() {
    }

    public static String safeUrl(String url) {
        return safeUrl(url, false);
    }

    private static String safeUrl(String url, boolean hideEveryHost) {
        if (url == null || url.length() == 0) {
            return "";
        }
        String value = url.trim();
        int query = value.indexOf('?');
        int fragment = value.indexOf('#');
        int end = value.length();
        if (query >= 0 && query < end) {
            end = query;
        }
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        value = value.substring(0, end);
        int schemeEnd = value.indexOf("://");
        if (schemeEnd < 0) {
            return redactAddresses(value);
        }
        String scheme = value.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
        int authorityStart = schemeEnd + 3;
        int authorityEnd = value.indexOf('/', authorityStart);
        if (authorityEnd < 0) {
            authorityEnd = value.length();
        }
        String authority = value.substring(authorityStart, authorityEnd);
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }
        if (hideEveryHost || isPrivateHost(authority)) {
            authority = maskAuthority(authority);
        }
        return scheme + "://" + authority + value.substring(authorityEnd);
    }

    public static String sanitize(String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        String value = text;
        Matcher assignments = SENSITIVE_ASSIGNMENT.matcher(value);
        StringBuffer out = new StringBuffer();
        while (assignments.find()) {
            assignments.appendReplacement(out, Matcher.quoteReplacement(
                    assignments.group(1) + assignments.group(2) + REDACTED));
        }
        assignments.appendTail(out);
        value = SENSITIVE_QUERY.matcher(out.toString()).replaceAll("$1" + REDACTED);
        value = SENSITIVE_HEADER.matcher(value).replaceAll("$1" + REDACTED);
        value = replaceUrls(value);
        return redactAddresses(value);
    }

    private static String replaceUrls(String text) {
        Matcher urls = URL.matcher(text);
        StringBuffer out = new StringBuffer();
        while (urls.find()) {
            String url = urls.group();
            int end = url.length();
            while (end > 0 && (url.charAt(end - 1) == '.' || url.charAt(end - 1) == '!'
                    || url.charAt(end - 1) == ':')) {
                end--;
            }
            String suffix = url.substring(end);
            urls.appendReplacement(out, Matcher.quoteReplacement(
                    safeUrl(url.substring(0, end), true) + suffix));
        }
        urls.appendTail(out);
        return out.toString();
    }

    private static String redactAddresses(String text) {
        StringBuffer out = new StringBuffer();
        Matcher bracketed = IPV6_BRACKETED.matcher(text);
        while (bracketed.find()) {
            String replacement = isPrivateIpv6(bracketed.group(1))
                    ? HOST + nullable(bracketed.group(3)) : bracketed.group();
            bracketed.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        bracketed.appendTail(out);

        // Handle IPv4-mapped IPv6 before masking its embedded IPv4 suffix.
        Matcher ipv6 = IPV6.matcher(out.toString());
        out = new StringBuffer();
        while (ipv6.find()) {
            String replacement = isPrivateIpv6(ipv6.group()) ? HOST : ipv6.group();
            ipv6.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        ipv6.appendTail(out);

        Matcher ipv4 = IPV4.matcher(out.toString());
        out = new StringBuffer();
        while (ipv4.find()) {
            String replacement = isPrivateIpv4(ipv4.group(1))
                    ? HOST + nullable(ipv4.group(2)) : ipv4.group();
            ipv4.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        ipv4.appendTail(out);
        return INTERNAL_HOSTNAME.matcher(out.toString()).replaceAll(HOST);
    }

    private static String nullable(String value) {
        return value == null ? "" : value;
    }

    private static String maskAuthority(String authority) {
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            return close >= 0 ? HOST + authority.substring(close + 1) : HOST;
        }
        int colon = authority.lastIndexOf(':');
        return colon >= 0 ? HOST + authority.substring(colon) : HOST;
    }

    private static boolean isPrivateHost(String authority) {
        if (authority == null || authority.length() == 0) {
            return false;
        }
        String host = authority.toLowerCase(Locale.ROOT);
        if (host.startsWith("[")) {
            int close = host.indexOf(']');
            if (close >= 0) {
                host = host.substring(1, close);
            }
        } else {
            int colon = host.lastIndexOf(':');
            if (colon >= 0 && colon == host.indexOf(':')) {
                host = host.substring(0, colon);
            }
        }
        int zone = host.indexOf('%');
        if (zone >= 0) {
            host = host.substring(0, zone);
        }
        if (host.indexOf(':') >= 0) {
            return isPrivateIpv6(host);
        }
        if (host.indexOf('.') >= 0) {
            return isPrivateIpv4(host) || INTERNAL_HOSTNAME.matcher(host).matches();
        }
        return host.length() > 0;
    }

    private static boolean isPrivateIpv4(String host) {
        if (host == null || !host.matches("(?:\\d{1,3}\\.){3}\\d{1,3}")) {
            return false;
        }
        String[] parts = host.split("\\.");
        int a = Integer.parseInt(parts[0]);
        int b = Integer.parseInt(parts[1]);
        int c = Integer.parseInt(parts[2]);
        int d = Integer.parseInt(parts[3]);
        if (a > 255 || b > 255 || c > 255 || d > 255) {
            return false;
        }
        return a == 0 || a == 10 || a == 127 || a >= 224
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                // Documentation, benchmark and reserved ranges are not public servers.
                || (a == 192 && b == 0 && (c == 0 || c == 2))
                || (a == 198 && (b == 18 || b == 19 || b == 51))
                || (a == 203 && b == 0 && c == 113);
    }

    private static boolean isPrivateIpv6(String host) {
        if (host == null) {
            return false;
        }
        byte[] bytes = ipv6Bytes(host.toLowerCase(Locale.ROOT));
        if (bytes == null) {
            return false;
        }
        boolean zeroPrefix = true;
        for (int i = 0; i < 15; i++) {
            zeroPrefix &= bytes[i] == 0;
        }
        if (zeroPrefix || (bytes[0] & 0xff) == 0xff
                || (bytes[0] & 0xfe) == 0xfc
                || (bytes[0] == 0xfe && (bytes[1] & 0xfc) == 0x80)
                || (bytes[0] == 0x20 && bytes[1] == 0x01 && bytes[2] == 0x0d
                && (bytes[3] & 255) == 0xb8)
                || (bytes[0] == 0x01 && bytes[1] == 0 && bytes[2] == 0 && bytes[3] == 0
                && bytes[4] == 0 && bytes[5] == 0 && bytes[6] == 0 && bytes[7] == 0)) {
            return true;
        }
        boolean mapped = true;
        for (int i = 0; i < 10; i++) {
            mapped &= bytes[i] == 0;
        }
        mapped &= (bytes[10] & 255) == 0xff && (bytes[11] & 255) == 0xff;
        if (mapped) {
            return isPrivateIpv4(ipv4String(bytes));
        }
        for (int i = 0; i < 12; i++) {
            zeroPrefix &= bytes[i] == 0;
        }
        return zeroPrefix && isPrivateIpv4(ipv4String(bytes));
    }

    private static byte[] ipv6Bytes(String value) {
        if (value.indexOf('.') >= 0) {
            int colon = value.lastIndexOf(':');
            if (colon < 0) {
                return null;
            }
            String[] parts = value.substring(colon + 1).split("\\.");
            if (parts.length != 4) {
                return null;
            }
            try {
                int a = Integer.parseInt(parts[0]);
                int b = Integer.parseInt(parts[1]);
                int c = Integer.parseInt(parts[2]);
                int d = Integer.parseInt(parts[3]);
                if (a > 255 || b > 255 || c > 255 || d > 255) {
                    return null;
                }
                value = value.substring(0, colon + 1)
                        + Integer.toHexString((a << 8) | b) + ":"
                        + Integer.toHexString((c << 8) | d);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        int compressed = value.indexOf("::");
        if (compressed >= 0 && compressed != value.lastIndexOf("::")) {
            return null;
        }
        String[] left = compressed >= 0
                ? (value.substring(0, compressed).length() == 0 ? new String[0]
                        : value.substring(0, compressed).split(":")) : value.split(":");
        String[] right = compressed >= 0
                ? (value.substring(compressed + 2).length() == 0 ? new String[0]
                        : value.substring(compressed + 2).split(":")) : new String[0];
        int count = left.length + right.length;
        if ((compressed >= 0 && count >= 8) || (compressed < 0 && count != 8)) {
            return null;
        }
        int missing = compressed >= 0 ? 8 - count : 0;
        int[] words = new int[8];
        int at = 0;
        try {
            for (String word : left) {
                words[at++] = Integer.parseInt(word, 16);
            }
            for (int i = 0; i < missing; i++) {
                words[at++] = 0;
            }
            for (String word : right) {
                words[at++] = Integer.parseInt(word, 16);
            }
        } catch (NumberFormatException ignored) {
            return null;
        }
        byte[] bytes = new byte[16];
        for (int i = 0; i < 8; i++) {
            if (words[i] < 0 || words[i] > 0xffff) {
                return null;
            }
            bytes[i * 2] = (byte) (words[i] >> 8);
            bytes[i * 2 + 1] = (byte) words[i];
        }
        return bytes;
    }

    private static String ipv4String(byte[] bytes) {
        return (bytes[12] & 255) + "." + (bytes[13] & 255) + "."
                + (bytes[14] & 255) + "." + (bytes[15] & 255);
    }
}
