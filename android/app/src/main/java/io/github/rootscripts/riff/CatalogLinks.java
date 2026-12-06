package io.github.rootscripts.riff;

import android.net.Uri;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Resolves shared track links to a title for a YouTube Music search. */
final class CatalogLinks {
  private static final Pattern SPOTIFY = Pattern.compile("/(?:intl-[A-Za-z-]+/)?track/([A-Za-z0-9]{22})/?");
  private static final Pattern DEEZER = Pattern.compile("/(?:[a-z]{2}/)?track/([0-9]+)/?");

  static String endpoint(String value) {
    Uri uri = Uri.parse(value);
    if (!"https".equals(uri.getScheme()) || uri.getPath() == null) return null;
    if ("open.spotify.com".equalsIgnoreCase(uri.getHost())) {
      Matcher match = SPOTIFY.matcher(uri.getPath());
      if (match.matches()) return "https://open.spotify.com/oembed?url="
          + Uri.encode("https://open.spotify.com/track/" + match.group(1));
    }
    if ("www.deezer.com".equalsIgnoreCase(uri.getHost()) || "deezer.com".equalsIgnoreCase(uri.getHost())) {
      Matcher match = DEEZER.matcher(uri.getPath());
      if (match.matches()) return "https://api.deezer.com/track/" + match.group(1);
    }
    return null;
  }

  static String lookup(String value) throws Exception {
    String api = endpoint(value);
    if (api == null) return null;
    HttpURLConnection http = (HttpURLConnection) new URL(api).openConnection();
    http.setConnectTimeout(8000);
    http.setReadTimeout(8000);
    try (InputStream input = http.getInputStream()) {
      JSONObject info = new JSONObject(new String(Io.read(input), StandardCharsets.UTF_8));
      String title = info.getString("title").trim();
      if (title.isEmpty()) throw new java.io.IOException("O catálogo não informou o título da faixa.");
      JSONObject artist = info.optJSONObject("artist");
      return artist == null ? title : title + " " + artist.optString("name");
    } finally {
      http.disconnect();
    }
  }
}
