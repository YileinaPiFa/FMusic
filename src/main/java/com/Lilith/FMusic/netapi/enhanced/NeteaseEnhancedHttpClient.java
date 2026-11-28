package com.Lilith.FMusic.netapi.enhanced;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.util.StatCollector;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.message.BasicNameValuePair;

import com.Lilith.FMusic.server.core.FMusic;
import com.Lilith.FMusic.server.core.music.MusicHttpClient;
import com.Lilith.FMusic.server.core.objs.CookieObj;
import com.Lilith.FMusic.server.core.objs.HttpResObj;

/**
 * HTTP client for the NeteaseCloudMusicApiEnhanced gateway.
 */
public final class NeteaseEnhancedHttpClient {

    public static final String BASE_URL = "https://api.ylnpf.cn";

    private NeteaseEnhancedHttpClient() {}

    public static String buildCookieString() {
        if (FMusic.cookie == null || FMusic.cookie.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (CookieObj cookie : FMusic.cookie) {
            if (cookie == null || cookie.name == null || cookie.name.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(cookie.name)
                .append('=')
                .append(cookie.value == null ? "" : cookie.value);
        }
        return sb.toString();
    }

    public static HttpResObj get(String endpoint, Map<String, String> params, boolean includeCookie) {
        if (!MusicHttpClient.isReady()) {
            return null;
        }
        try {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("randomCNIP", "true");
            if (params != null) {
                query.putAll(params);
            }
            if (includeCookie) {
                String cookie = buildCookieString();
                if (!cookie.isEmpty()) {
                    query.put("cookie", cookie);
                }
                query.put("timestamp", String.valueOf(System.currentTimeMillis()));
            }
            String url = buildUrl(endpoint, query);
            HttpGet request = new HttpGet(url);
            request.setHeader("Accept", "application/json");
            request.setHeader("User-Agent", MusicHttpClient.UserAgent);
            return execute(request);
        } catch (Exception e) {
            FMusic.log.data(StatCollector.translateToLocal("fmusic.log.core.web_fetch_err"));
            e.printStackTrace();
            return null;
        }
    }

    public static HttpResObj post(String endpoint, Map<String, String> params, boolean includeCookie) {
        if (!MusicHttpClient.isReady()) {
            return null;
        }
        try {
            String url = BASE_URL + normalizeEndpoint(endpoint)
                + "?randomCNIP=true&timestamp="
                + System.currentTimeMillis();
            HttpPost request = new HttpPost(url);
            request.setHeader("Accept", "application/json");
            request.setHeader("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            request.setHeader("User-Agent", MusicHttpClient.UserAgent);

            List<NameValuePair> form = new ArrayList<>();
            if (params != null) {
                for (Map.Entry<String, String> entry : params.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        form.add(new BasicNameValuePair(entry.getKey(), entry.getValue()));
                    }
                }
            }
            if (includeCookie) {
                String cookie = buildCookieString();
                if (!cookie.isEmpty()) {
                    form.add(new BasicNameValuePair("cookie", cookie));
                }
            }
            request.setEntity(new UrlEncodedFormEntity(form, StandardCharsets.UTF_8));
            return execute(request);
        } catch (Exception e) {
            FMusic.log.data(StatCollector.translateToLocal("fmusic.log.core.web_fetch_err"));
            e.printStackTrace();
            return null;
        }
    }

    /**
     * Resolve full-length audio URL via /meting/ without requiring VIP or custom headers.
     */
    public static String resolveMetingUrl(String id, int br) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            String requestUrl = BASE_URL + "/meting/?type=url&id="
                + URLEncoder.encode(id, StandardCharsets.UTF_8.toString())
                + "&br="
                + br;
            conn = (HttpURLConnection) new URL(requestUrl).openConnection();
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = conn.getHeaderField("Location");
                if (location != null && !location.trim()
                    .isEmpty()) {
                    return new URL(new URL(requestUrl), location.trim()).toString();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    private static HttpResObj execute(org.apache.hc.core5.http.ClassicHttpRequest request) throws Exception {
        try (CloseableHttpResponse response = MusicHttpClient.client.execute(request)) {
            int httpCode = response.getCode();
            HttpEntity entity = response.getEntity();
            if (entity == null) {
                FMusic.log.data(StatCollector.translateToLocal("fmusic.log.core.web_fetch_err"));
                return null;
            }
            InputStream inputStream = entity.getContent();
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int length;
            while ((length = inputStream.read(buffer)) != -1) {
                result.write(buffer, 0, length);
            }
            inputStream.close();
            EntityUtils.consume(entity);
            String body = result.toString(StandardCharsets.UTF_8.toString());
            boolean ok = httpCode == 200;
            if (!ok) {
                FMusic.log.data(StatCollector.translateToLocalFormatted("fmusic.log.netapi.server_error", body));
            }
            return new HttpResObj(body, ok);
        }
    }

    private static String buildUrl(String endpoint, Map<String, String> params) throws Exception {
        StringBuilder sb = new StringBuilder(BASE_URL).append(normalizeEndpoint(endpoint));
        if (params != null && !params.isEmpty()) {
            boolean first = true;
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                sb.append(first ? '?' : '&');
                first = false;
                sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8.toString()))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8.toString()));
            }
        }
        return sb.toString();
    }

    private static String normalizeEndpoint(String endpoint) {
        if (endpoint == null || endpoint.isEmpty()) {
            return "/";
        }
        return endpoint.startsWith("/") ? endpoint : "/" + endpoint;
    }
}
