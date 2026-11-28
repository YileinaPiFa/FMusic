package com.Lilith.FMusic.netapi.enhanced;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.util.StatCollector;

import com.Lilith.FMusic.netapi.LyricDecoder;
import com.Lilith.FMusic.netapi.obj.music.info.InfoObj;
import com.Lilith.FMusic.netapi.obj.music.list.DataObj;
import com.Lilith.FMusic.netapi.obj.music.lyric.WLyricObj;
import com.Lilith.FMusic.netapi.obj.program.info.PrInfoObj;
import com.Lilith.FMusic.server.core.FMusic;
import com.Lilith.FMusic.server.core.IMusicApi;
import com.Lilith.FMusic.server.core.music.LyricSave;
import com.Lilith.FMusic.server.core.objs.HttpResObj;
import com.Lilith.FMusic.server.core.objs.SearchMusicObj;
import com.Lilith.FMusic.server.core.objs.message.ARG;
import com.Lilith.FMusic.server.core.objs.music.SearchPageObj;
import com.Lilith.FMusic.server.core.objs.music.SongInfoObj;
import com.Lilith.FMusic.server.core.objs.music.TrialInfoObj;
import com.Lilith.FMusic.server.core.saves.MusicListSave;
import com.Lilith.FMusic.server.core.utils.Function;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Server-side NetEase Cloud Music API implementation backed by NeteaseCloudMusicApiEnhanced.
 */
public class NeteaseEnhancedApiMain implements IMusicApi {

    private volatile boolean isUpdate;

    public NeteaseEnhancedApiMain() {
        FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.init"));

        HttpResObj res = NeteaseEnhancedHttpClient.get("/", null, false);
        if (res == null || !res.ok) {
            FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.init_fail"));
        }
    }

    @Override
    public boolean isBusy() {
        return isUpdate;
    }

    @Override
    public String getMusicId(String arg) {
        if (arg.contains("id=") && !arg.contains("/?userid")) {
            if (arg.contains("&uct2")) {
                return Function.getString(arg, "id=", "&uct2");
            } else if (arg.contains("&user")) {
                return Function.getString(arg, "id=", "&user");
            } else {
                return Function.getString(arg, "id=", null);
            }
        } else if (arg.contains("song/")) {
            if (arg.contains("/?userid")) {
                return Function.getString(arg, "song/", "/?userid");
            } else {
                return Function.getString(arg, "song/", null);
            }
        }
        return arg;
    }

    @Override
    public boolean checkId(String id) {
        return Function.isInteger(id);
    }

    @Override
    public String getId() {
        return "netapi";
    }

    @Override
    public SongInfoObj getMusic(String id, String player, boolean isList) {
        SongInfoObj info = getMusicDetail(id, player, isList);
        if (info != null) {
            return info;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", id);
        HttpResObj res = NeteaseEnhancedHttpClient.post("/dj/program/detail", params, true);
        if (res != null && res.ok) {
            try {
                PrInfoObj temp = FMusic.gson.fromJson(res.data, PrInfoObj.class);
                if (temp != null && temp.isOk()) {
                    return new SongInfoObj(
                        temp.getAuthor(),
                        temp.getName(),
                        temp.getId(),
                        temp.getAlia(),
                        player,
                        "电台",
                        isList,
                        temp.getLength(),
                        null,
                        false,
                        null,
                        getId());
                } else {
                    FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.song_empty"));
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return null;
    }

    private SongInfoObj getMusicDetail(String id, String player, boolean isList) {
        Map<String, String> detailParams = new LinkedHashMap<>();
        detailParams.put("ids", id);
        HttpResObj res = NeteaseEnhancedHttpClient.post("/song/detail", detailParams, true);
        if (res == null || !res.ok) {
            return null;
        }
        InfoObj temp = FMusic.gson.fromJson(res.data, InfoObj.class);
        if (temp == null || !temp.isOk()) {
            return null;
        }

        boolean isTrial = false;
        TrialInfoObj trialInfo = new TrialInfoObj();
        trialInfo.start = 0;
        trialInfo.end = 30;
        if (NeteaseEnhancedHttpClient.resolveMetingUrl(id, 320) == null) {
            Map<String, String> urlParams = new LinkedHashMap<>();
            urlParams.put("id", id);
            urlParams.put("level", "exhigh");
            HttpResObj urlRes = NeteaseEnhancedHttpClient.post("/song/url/v1", urlParams, true);
            if (urlRes == null || !urlRes.ok) {
                FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.copyright_fail"));
                return null;
            }
            JsonObject firstRow = extractFirstDataObject(urlRes.data);
            if (firstRow != null) {
                int code = firstRow.has("code") && !firstRow.get("code")
                    .isJsonNull() ? firstRow.get("code")
                        .getAsInt() : 200;
                JsonElement trialEl = firstRow.get("freeTrialInfo");
                if (trialEl != null && trialEl.isJsonObject()) {
                    JsonObject ft = trialEl.getAsJsonObject();
                    trialInfo.start = getInt(ft, "start", 0);
                    trialInfo.end = getInt(ft, "end", 30);
                    isTrial = trialInfo.end > trialInfo.start;
                } else if (code != 200) {
                    isTrial = true;
                }
            }
        }

        return new SongInfoObj(
            temp.getAuthor(),
            temp.getName(),
            id,
            temp.getAlia(),
            player,
            temp.getAl(),
            isList,
            temp.getLength(),
            temp.getPicUrl(),
            isTrial,
            trialInfo,
            getId());
    }

    @Override
    public String getPlayUrl(String id) {
        String metingUrl = NeteaseEnhancedHttpClient.resolveMetingUrl(id, 320);
        if (metingUrl != null && !metingUrl.isEmpty()) {
            return metingUrl;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", id);
        params.put("level", "exhigh");
        HttpResObj res = NeteaseEnhancedHttpClient.post("/song/url/v1", params, true);
        if (res != null && res.ok) {
            try {
                JsonObject row = extractFirstDataObject(res.data);
                if (row != null && row.has("url")
                    && !row.get("url")
                        .isJsonNull()) {
                    String url = row.get("url")
                        .getAsString();
                    if (url != null && !url.isEmpty()) {
                        return url;
                    }
                }
            } catch (Exception e) {
                FMusic.log.data(StatCollector.translateToLocalFormatted("fmusic.log.netapi.play_parse_err", res.data));
                e.printStackTrace();
            }
        }
        return null;
    }

    @Override
    public void setList(String id, Object sender) {
        final Thread thread = new Thread(() -> {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("id", id);
            HttpResObj res = NeteaseEnhancedHttpClient.post("/playlist/detail", params, true);
            if (res != null && res.ok) {
                try {
                    isUpdate = true;
                    DataObj obj = FMusic.gson.fromJson(res.data, DataObj.class);
                    if (obj != null) {
                        MusicListSave.addIdleList(obj.getPlaylist(), getId());
                        FMusic.side.sendMessageTask(
                            sender,
                            FMusic.getMessage().musicPlay.listMusic.get.replace(ARG.name, obj.getName()));
                    }
                } catch (Exception e) {
                    FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.list_error"));
                    e.printStackTrace();
                }
            }
            isUpdate = false;
        }, "FMusic_setList");
        thread.start();
    }

    @Override
    public LyricSave getLyric(String id) {
        LyricSave lyric = new LyricSave();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("id", id);
        HttpResObj res = NeteaseEnhancedHttpClient.post("/lyric/new", params, true);
        if (res != null && res.ok) {
            try {
                WLyricObj obj = FMusic.gson.fromJson(res.data, WLyricObj.class);
                LyricDecoder decoder = new LyricDecoder();
                for (int times = 0; times < 3; times++) {
                    if (decoder.check(obj)) {
                        FMusic.log
                            .data(StatCollector.translateToLocalFormatted("fmusic.log.netapi.lyric_retry", times));
                    } else {
                        if (decoder.isHave) {
                            lyric.setHaveLyric(FMusic.getConfig().sendLyric);
                            lyric.setLyric(decoder.getLyrics());
                            if (decoder.isHaveK) {
                                lyric.setKlyric(decoder.getKLyric());
                            }
                        }
                        return lyric;
                    }
                    Thread.sleep(1000);
                }
                FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.lyric_fail"));
            } catch (Exception e) {
                FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.lyric_parse_err"));
                e.printStackTrace();
            }
        }
        return lyric;
    }

    @Override
    public SearchPageObj search(String[] name, boolean isDefault) {
        StringBuilder nameBuilder = new StringBuilder();
        for (int a = isDefault ? 0 : 1; a < name.length; a++) {
            nameBuilder.append(name[a])
                .append(' ');
        }
        String keyword = nameBuilder.toString()
            .trim();
        if (keyword.isEmpty()) {
            return null;
        }

        Map<String, String> params = new LinkedHashMap<>();
        params.put("keywords", keyword);
        params.put("type", "1");
        params.put("limit", "30");
        params.put("offset", "0");

        HttpResObj res = NeteaseEnhancedHttpClient.post("/cloudsearch", params, true);
        List<SearchMusicObj> resData = parseSearchSongs(res);
        if (resData == null) {
            res = NeteaseEnhancedHttpClient.post("/search", params, true);
            resData = parseSearchSongs(res);
        }
        if (resData != null) {
            int maxPage = Math.max(1, (resData.size() + 9) / 10);
            return new SearchPageObj(resData, maxPage, getId());
        }
        FMusic.log.data(StatCollector.translateToLocal("fmusic.log.netapi.search_error"));
        return null;
    }

    private static List<SearchMusicObj> parseSearchSongs(HttpResObj res) {
        if (res == null || !res.ok || res.data == null || res.data.isEmpty()) {
            return null;
        }
        try {
            JsonElement rootEl = new JsonParser().parse(res.data);
            if (!rootEl.isJsonObject()) {
                return null;
            }
            JsonObject root = rootEl.getAsJsonObject();
            JsonElement resultEl = root.get("result");
            if (resultEl == null || !resultEl.isJsonObject()) {
                return null;
            }
            JsonElement songsEl = resultEl.getAsJsonObject()
                .get("songs");
            if (songsEl == null || !songsEl.isJsonArray()) {
                return null;
            }
            JsonArray arr = songsEl.getAsJsonArray();
            List<SearchMusicObj> list = new ArrayList<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject song = el.getAsJsonObject();
                String id = getString(song, "id");
                String title = getString(song, "name");
                if (id.isEmpty() || title.isEmpty()) {
                    continue;
                }
                String artists = extractArtists(song);
                String album = extractAlbum(song);
                list.add(new SearchMusicObj(id, title, artists, album));
            }
            return list;
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    private static String extractArtists(JsonObject song) {
        JsonElement arEl = song.has("ar") ? song.get("ar") : song.get("artists");
        if (arEl == null || !arEl.isJsonArray()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (JsonElement el : arEl.getAsJsonArray()) {
            if (el.isJsonObject()) {
                String n = getString(el.getAsJsonObject(), "name");
                if (!n.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(n);
                }
            }
        }
        return sb.toString();
    }

    private static String extractAlbum(JsonObject song) {
        JsonElement alEl = song.has("al") ? song.get("al") : song.get("album");
        if (alEl != null && alEl.isJsonObject()) {
            return getString(alEl.getAsJsonObject(), "name");
        }
        return "";
    }

    private static JsonObject extractFirstDataObject(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            JsonElement rootEl = new JsonParser().parse(json);
            if (!rootEl.isJsonObject()) {
                return null;
            }
            JsonElement dataEl = rootEl.getAsJsonObject()
                .get("data");
            if (dataEl != null && dataEl.isJsonArray()) {
                JsonArray arr = dataEl.getAsJsonArray();
                if (arr.size() > 0 && arr.get(0)
                    .isJsonObject()) {
                    return arr.get(0)
                        .getAsJsonObject();
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) {
            return "";
        }
        return el.getAsString();
    }

    private static int getInt(JsonObject obj, String key, int def) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) {
            return def;
        }
        try {
            return el.getAsInt();
        } catch (Exception ignored) {
            return def;
        }
    }
}
