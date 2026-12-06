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
    conn.setConnectTimeout(10000);
    conn.setReadTimeout(15000);
    return conn;
  }

  private static JSONObject json(String url) throws Exception {
    HttpURLConnection conn = connect(url);
    try (InputStream input = conn.getInputStream()) {
      JSONObject obj = new JSONObject(new String(Io.read(input), StandardCharsets.UTF_8));
      if (obj.has("error")) throw new IOException("Deezer indisponível: " + obj.getJSONObject("error").optString("message"));
      return obj;
    } finally { conn.disconnect(); }
  }

  static List<Track> search(String query, boolean deezer) throws Exception {
    String endpoint = CatalogLinks.endpoint(query);
    if (deezer && endpoint != null && endpoint.startsWith("https://api.deezer.com/track/"))
      return List.of(deezerTrack(json(endpoint)));
    String title = CatalogLinks.lookup(query);
    String term = title == null ? query : title;
    List<Track> tracks = new ArrayList<>();
    if (deezer) {
      JSONArray hits = json("https://api.deezer.com/search/track?limit=20&q=" + Uri.encode(term)).getJSONArray("data");
      for (int i = 0; i < hits.length(); i++) tracks.add(deezerTrack(hits.getJSONObject(i)));
    } else if (Online.validSource(term)) {
      String id = ServiceList.YouTube.getStreamLHFactory().getId(term);
      String url = "https://music.youtube.com/watch?v=" + id;
      JSONObject info = json("https://www.youtube.com/oembed?format=json&url=" + Uri.encode(url.replace("music.youtube", "www.youtube")));
      Track track = new Track("yt_" + id, info.getString("title"), info.optString("author_name"), url);
      track.source = url;
      track.artwork = info.optString("thumbnail_url");
      tracks.add(track);
    } else {
      List<InfoItem> hits;
      try {
        hits = youtubeHits(term, List.of(MUSIC_SONGS));
      } catch (Exception failure) {
        android.util.Log.w("MusicCatalog", "Busca de músicas indisponível", failure);
        hits = List.of();
      }
      if (hits.isEmpty()) hits = youtubeHits(term, List.of("videos"));
      for (InfoItem item : hits) {
        if (!(item instanceof StreamInfoItem)) continue;
        StreamInfoItem hit = (StreamInfoItem)item;
        String id = ServiceList.YouTube.getStreamLHFactory().getId(hit.getUrl());
        Track t = new Track("yt_" + id, hit.getName(), hit.getUploaderName(), hit.getUrl());
        t.source = "https://music.youtube.com/watch?v=" + id;
        t.duration = Math.max(0, hit.getDuration()) * 1000L;
        if (!hit.getThumbnails().isEmpty()) t.artwork = hit.getThumbnails().get(0).getUrl();
        tracks.add(t);
      }
    }
    return tracks;
  }

  private static List<InfoItem> youtubeHits(String term, List<String> filters) throws Exception {
    SearchExtractor extractor = ServiceList.YouTube.getSearchExtractor(term, filters, "");
    extractor.fetchPage();
    return extractor.getInitialPage().getItems();
  }

  private static Track deezerTrack(JSONObject hit) throws Exception {
    String id = hit.getString("id");
    String page = "https://www.deezer.com/track/" + id;
    Track track = new Track("dz_" + id, hit.getString("title"), hit.getJSONObject("artist").getString("name"), page);
    track.source = page;
    JSONObject album = hit.optJSONObject("album");
    if (album != null) {
      track.album = album.optString("title");
      track.artwork = album.optString("cover_medium");
    }
    return track;
  }

  static Online.Stream stream(String source) throws Exception {
    Online.Stream result = new Online.Stream();
    String api = CatalogLinks.endpoint(source);
    if (api != null && api.startsWith("https://api.deezer.com/track/")) {
      result.url = json(api).optString("preview");
      if (!result.url.startsWith("https://")) throw new IOException("Esta faixa não tem prévia disponível no Deezer.");
      return result;
    }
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
