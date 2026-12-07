package io.github.rootscripts.riff;

import android.net.Uri;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.*;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.stream.*;
import static org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory.MUSIC_SONGS;

final class MusicCatalog {
  static final String USER_AGENT = "JNA-MUSIC/1.9 (https://github.com/jeancssantos1996-svg/JNA-MUSIC)";
  private static final Downloader HTTP = new Downloader() {
    @Override public Response execute(Request request) throws IOException {
      HttpURLConnection conn = connect(request.url());
      try {
        conn.setRequestMethod(request.httpMethod());
        for (Map.Entry<String,List<String>> entry : request.headers().entrySet())
          for (String v : entry.getValue()) conn.addRequestProperty(entry.getKey(), v);
        byte[] data = request.dataToSend();
        if (data != null) {
          conn.setDoOutput(true);
          try (OutputStream out = conn.getOutputStream()) { out.write(data); }
        }
        int status = conn.getResponseCode();
        try (InputStream input = status >= 400 ? conn.getErrorStream() : conn.getInputStream()) {
          return new Response(status, conn.getResponseMessage(), conn.getHeaderFields(),
              input == null ? "" : new String(Io.read(input), StandardCharsets.UTF_8), conn.getURL().toString());
        }
      } finally { conn.disconnect(); }
    }
  };

  static void init() { NewPipe.init(HTTP, new Localization("pt", "BR")); }

  private static HttpURLConnection connect(String url) throws IOException {
    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
    conn.setRequestProperty("User-Agent", USER_AGENT);
    conn.setConnectTimeout(10000);
    conn.setReadTimeout(15000);
    return conn;
  }

  private static JSONObject json(String url) throws Exception {
    HttpURLConnection conn = connect(url);
    try (InputStream input = conn.getInputStream()) {
      JSONObject obj = new JSONObject(new String(Io.read(input), StandardCharsets.UTF_8));
      if (obj.has("error")) throw new IOException("Catálogo indisponível: " + obj.getJSONObject("error").optString("message"));
      return obj;
    } finally { conn.disconnect(); }
  }

  interface NextPage { Result load() throws Exception; }

  static final class Result {
    final List<Track> tracks;
    final NextPage next;
    Result(List<Track> tracks, NextPage next) { this.tracks = tracks; this.next = next; }
  }

  static final String[] NAMES = {"YouTube Music", "Biblioteca", "Openverse", "Commons", "freeCodeCamp"};

  static Result firstPage(String query, int platform) throws Exception {
    String title = CatalogLinks.lookup(query);
    String term = title == null ? query : title;
    List<Track> tracks = new ArrayList<>();
    if (platform == 4) return freeCodeCamp(term);
    if (platform == 2) return openverse(term, 1);
    if (platform == 3) return commons(term, null);
    if (Online.validSource(term)) {
      String id = ServiceList.YouTube.getStreamLHFactory().getId(term);
      String url = "https://music.youtube.com/watch?v=" + id;
      JSONObject info = json("https://www.youtube.com/oembed?format=json&url=" + Uri.encode(url.replace("music.youtube", "www.youtube")));
      Track track = new Track("yt_" + id, info.getString("title"), info.optString("author_name"), url);
      track.source = url;
      track.artwork = info.optString("thumbnail_url");
      tracks.add(track);
    } else {
      try {
        Result music = youtubeFirst(term, List.of(MUSIC_SONGS));
        if (!music.tracks.isEmpty()) return music;
      } catch (Exception failure) {
        android.util.Log.w("MusicCatalog", "Busca de músicas indisponível", failure);
      }
      return youtubeFirst(term, List.of("videos"));
    }
    return new Result(tracks, null);
  }

  private static Result freeCodeCamp(String term) {
    String[][] songs = {
      {"Scratching The Surface", "scratching-the-surface", "265"},
      {"Can't Stay Down", "can't-stay-down", "255"},
      {"Still Learning", "still-learning", "231"},
      {"Cruising for a Musing", "cruising-for-a-musing", "214"},
      {"Never Not Favored", "never-not-favored", "215"},
      {"From the Ground Up", "from-the-ground-up", "192"},
      {"Walking on Air", "walking-on-air", "205"},
      {"Can't Stop Me. Can't Even Slow Me Down.", "cant-stop-me-cant-even-slow-me-down", "232"},
      {"The Surest Way Out is Through", "the-surest-way-out-is-through", "190"},
      {"Chasing That Feeling", "chasing-that-feeling", "163"},
    };
    List<Track> tracks = new ArrayList<>();
    String query = term.toLowerCase(Locale.ROOT).trim();
    for (String[] song : songs) {
      if (!(song[0] + " Quincy Larson freeCodeCamp").toLowerCase(Locale.ROOT).contains(query)) continue;
      String url = "https://cdn.freecodecamp.org/curriculum/js-music-player/" + song[1] + ".mp3";
      Track track = new Track("fcc_" + song[1], song[0], "Quincy Larson", url);
      track.source = url;
      track.duration = Long.parseLong(song[2]) * 1000;
      track.page = "https://github.com/freeCodeCamp/freeCodeCamp/blob/main/curriculum/challenges/english/blocks/workshop-music-player/67473042e8751eac62fafc82.md";
      tracks.add(track);
    }
    return new Result(tracks, null);
  }

  private static Result openverse(String query, int page) throws Exception {
    Uri url = Uri.parse("https://api.openverse.org/v1/audio/").buildUpon()
        .appendQueryParameter("q", query).appendQueryParameter("category", "music").appendQueryParameter("excluded_source", "freesound")
        .appendQueryParameter("page_size", "20").appendQueryParameter("page", String.valueOf(page)).build();
    JSONObject data = json(url.toString());
    JSONArray hits = data.getJSONArray("results");
    List<Track> tracks = new ArrayList<>();
    for (int i = 0; i < hits.length(); i++) {
      JSONObject hit = hits.getJSONObject(i);
      String media = hit.optString("url");
      if (!media.startsWith("https://") || media.contains("/previews/") || media.contains("/preview/")) continue;
      Track track = new Track("ov_" + hit.getString("id"), hit.getString("title"), hit.optString("creator", "Artista desconhecido"), media);
      track.source = media;
      track.duration = hit.optLong("duration");
      track.artwork = hit.optString("thumbnail");
      track.page = hit.optString("foreign_landing_url");
      track.license = hit.optString("license").toUpperCase(Locale.ROOT) + " " + hit.optString("license_version");
      tracks.add(track);
    }
    return new Result(tracks, page < data.optInt("page_count") ? () -> openverse(query, page + 1) : null);
  }

  private static Result commons(String term, JSONObject continuation) throws Exception {
    Uri.Builder api = Uri.parse("https://commons.wikimedia.org/w/api.php").buildUpon()
        .appendQueryParameter("action", "query").appendQueryParameter("format", "json")
        .appendQueryParameter("formatversion", "2").appendQueryParameter("generator", "search")
        .appendQueryParameter("gsrsearch", term + " filetype:audio").appendQueryParameter("gsrnamespace", "6")
        .appendQueryParameter("gsrlimit", "20").appendQueryParameter("prop", "imageinfo")
        .appendQueryParameter("iiprop", "url|mime|extmetadata")
        .appendQueryParameter("iiextmetadatafilter", "Artist|LicenseShortName");
    if (continuation != null) {
      Iterator<String> keys = continuation.keys();
      while (keys.hasNext()) { String k = keys.next(); api.appendQueryParameter(k, continuation.getString(k)); }
    }
    JSONObject data = json(api.build().toString());
    JSONObject found = data.optJSONObject("query");
    JSONArray pages = found == null ? null : found.optJSONArray("pages");
    List<Track> tracks = new ArrayList<>();
    for (int i = 0; pages != null && i < pages.length(); i++) {
      JSONObject hit = pages.getJSONObject(i);
      JSONArray infos = hit.optJSONArray("imageinfo");
      if (infos == null || infos.length() == 0) continue;
      JSONObject file = infos.getJSONObject(0);
      String mime = file.optString("mime");
      if (!(mime.startsWith("audio/") || mime.equals("application/ogg")) || mime.contains("midi")) continue;
      String media = file.optString("url");
      if (!media.startsWith("https://upload.wikimedia.org/")) continue;
      JSONObject meta = file.optJSONObject("extmetadata");
      String artist = metadata(meta, "Artist");
      String title = hit.getString("title").replaceFirst("^File:", "").replaceFirst("[.][A-Za-z0-9]{2,5}$", "");
      Track track = new Track("wc_" + hit.getLong("pageid"), title, artist.isBlank() ? "Wikimedia Commons" : artist, media);
      track.source = media;
      track.page = file.optString("descriptionurl");
      track.license = metadata(meta, "LicenseShortName");
      tracks.add(track);
    }
    JSONObject next = data.optJSONObject("continue");
    return new Result(tracks, next == null ? null : () -> commons(term, next));
  }

  private static String metadata(JSONObject meta, String key) {
    JSONObject field = meta == null ? null : meta.optJSONObject(key);
    return field == null ? "" : android.text.Html.fromHtml(field.optString("value"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
  }

  private static Result youtubeFirst(String term, List<String> filters) throws Exception {
    SearchExtractor extractor = ServiceList.YouTube.getSearchExtractor(term, filters, "");
    extractor.fetchPage();
    return youtubePage(extractor, extractor.getInitialPage());
  }

  private static Result youtubePage(SearchExtractor extractor, ListExtractor.InfoItemsPage<InfoItem> page) throws Exception {
    List<Track> tracks = new ArrayList<>();
    for (InfoItem item : page.getItems()) {
        if (!(item instanceof StreamInfoItem)) continue;
        StreamInfoItem hit = (StreamInfoItem)item;
        String id = ServiceList.YouTube.getStreamLHFactory().getId(hit.getUrl());
        Track t = new Track("yt_" + id, hit.getName(), hit.getUploaderName(), hit.getUrl());
        t.source = "https://music.youtube.com/watch?v=" + id;
        t.duration = Math.max(0, hit.getDuration()) * 1000L;
        hit.getThumbnails().stream().max(Comparator.comparingInt(image -> image.getWidth()))
            .ifPresent(image -> t.artwork = image.getUrl());
        tracks.add(t);
    }
    Page token = page.getNextPage();
    return new Result(tracks, Page.isValid(token) ? () -> youtubePage(extractor, extractor.getPage(token)) : null);
  }

  private static final android.util.LruCache<String, Online.Stream> recent = new android.util.LruCache<>(12);

  static Online.Stream stream(String source) throws Exception {
    Online.Stream cached = recent.get(source);
    if (cached != null && System.currentTimeMillis() - cached.time < 300000L) return cached;
    Online.Stream fresh = resolveStream(source);
    recent.put(source, fresh);
    return fresh;
  }

  static void expire(String source) { recent.remove(source); }

  private static Online.Stream resolveStream(String source) throws Exception {
    Online.Stream result = new Online.Stream();
    if (!Online.validSource(source)) throw new IOException("Esta fonte não está mais disponível.");
    String id = ServiceList.YouTube.getStreamLHFactory().getId(source);
    StreamExtractor extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=" + id);
    extractor.fetchPage();
    List<AudioStream> streams = extractor.getAudioStreams();
    if (streams != null)
      for (AudioStream s : streams) {
        if (s.isUrl() && s.getContent().startsWith("https://") &&
            (s.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP || s.getDeliveryMethod() == DeliveryMethod.HLS)) {
          result.url = s.getContent();
          result.hls = s.getDeliveryMethod() == DeliveryMethod.HLS;
          return result;
        }
      }
    throw new IOException("O YouTube não disponibilizou áudio desta faixa para o player nativo.");
  }
}
