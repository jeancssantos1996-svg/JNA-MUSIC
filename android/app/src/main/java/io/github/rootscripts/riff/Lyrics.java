package io.github.rootscripts.riff;

import android.content.Context;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import android.net.Uri;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

public final class Lyrics {
  public static final class Line {
    public final long time;
    public final String text;

    Line(long time, String text) {
      this.time = time;
      this.text = text;
    }
  }

  private static final Pattern TIMESTAMP =
      Pattern.compile("\\[(\\d+):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

  public static List<Line> parse(String lrc) {
    List<Line> lines = new ArrayList<>();
    long offset = 0;
    Matcher adjustment =
        Pattern.compile("\\[offset:([+-]?\\d+)]", Pattern.CASE_INSENSITIVE).matcher(lrc);
    if (adjustment.find())
      try {
        offset = Long.parseLong(adjustment.group(1));
      } catch (NumberFormatException ignored) {
      }
    for (String line : lrc.split("\\r?\\n")) {
      Matcher m = TIMESTAMP.matcher(line);
      List<Long> times = new ArrayList<>();
      int end = 0;
      while (m.find()) {
        String fraction = m.group(3);
        long millis = fraction == null ? 0 : Integer.parseInt((fraction + "000").substring(0, 3));
        times.add(
            Long.parseLong(m.group(1)) * 60000
                + Long.parseLong(m.group(2)) * 1000
                + millis
                + offset);
        end = m.end();
      }
      String text = line.substring(end).trim();
      if (times.isEmpty() && !line.matches("\\[[a-zA-Z]+:.*]")) lines.add(new Line(-1, text));
      else for (Long time : times) lines.add(new Line(Math.max(0, time), text));
    }
    boolean synced = lines.stream().anyMatch(l -> l.time >= 0);
    if (synced) {
      lines.removeIf(l -> l.time < 0);
      lines.sort(Comparator.comparingLong(l -> l.time));
    }
    return lines;
  }

  public static int active(List<Line> lines, long position) {
    int result = -1;
    for (int i = 0; i < lines.size(); i++)
      if (lines.get(i).time >= 0 && lines.get(i).time <= position) result = i;
    return result;
  }

  private static File file(Context c, Track t) {
    File folder = new File(c.getFilesDir(), "lyrics");
    folder.mkdirs();
    return new File(folder, t.id.replaceAll("[^a-zA-Z0-9_-]", "_") + ".lrc");
  }

  public static void save(Context c, Track t, String text) throws Exception {
    Files.write(file(c, t).toPath(), text.getBytes(StandardCharsets.UTF_8));
  }

  public static String get(Context c, Track t, boolean online) throws Exception {
    File cache = file(c, t);
    if (cache.isFile())
      return new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8);
    if (!online) return "";
    String artist = cleanArtist(t.artist);
    String title = cleanTitle(t.title, artist);
    Uri.Builder query = Uri.parse("https://lrclib.net/api/get").buildUpon()
        .appendQueryParameter("track_name", title).appendQueryParameter("artist_name", artist);
    if (t.duration > 0) query.appendQueryParameter("duration", String.valueOf(t.duration / 1000));
    if (t.album != null && !t.album.isBlank()) query.appendQueryParameter("album_name", t.album);
    String text = "";
    Exception firstFailure = null;
    try {
      JSONObject lr = read(query.build());
      text = field(lr, "syncedLyrics");
      if (text.isBlank()) text = field(lr, "plainLyrics");
      if (text.isBlank() && lr.optBoolean("instrumental")) return "Instrumental";
    } catch (Exception e) { firstFailure = e; }
    if (text.isBlank()) text = alternative(t);
    if (!text.isBlank()) {
      if (cache.isFile()) return new String(Files.readAllBytes(cache.toPath()), StandardCharsets.UTF_8);
      save(c, t, text);
    } else if (firstFailure != null) throw firstFailure;
    return text;
  }

  static String cleanArtist(String artist) {
    return artist.trim().replaceFirst("(?i)\\s*[-–]\\s*Topic$", "").trim();
  }

  static String cleanTitle(String title, String artist) {
    String name = title.trim().replaceFirst("(?i)^" + Pattern.quote(artist) + "\\s+[-–—]\\s+", "");
    return name.replaceFirst("(?iu)\\s*[\\[(](?:official (?:music )?(?:video|audio)|clipe oficial|vídeo oficial|áudio oficial|letra|lyrics)[\\])]\\s*$", "").trim();
  }

  static String alternative(Track t) throws Exception {
    String artist = cleanArtist(t.artist);
    String title = cleanTitle(t.title, artist);
    if (artist.isBlank() || title.isBlank()) return "";
    return field(read(Uri.parse("https://api.lyrics.ovh/v1").buildUpon()
        .appendPath(artist).appendPath(title).build()), "lyrics");
  }

  private static String field(JSONObject data, String key) {
    return data.isNull(key) ? "" : data.optString(key).trim();
  }

  private static JSONObject read(Uri url) throws Exception {
    HttpURLConnection conn = (HttpURLConnection)new URL(url.toString()).openConnection();
    conn.setConnectTimeout(7000);
    conn.setReadTimeout(10000);
    conn.setRequestProperty("User-Agent", "JNA-MUSIC/1.8 (https://github.com/jeancssantos1996-svg/JNA-MUSIC)");
    try {
      int code = conn.getResponseCode();
      if (code == 404) return new JSONObject();
      if (code != 200) throw new IOException("Serviço de letras indisponível (" + code + ").");
      try (InputStream in = conn.getInputStream()) {
        return new JSONObject(new String(Io.read(in), StandardCharsets.UTF_8));
      }
    } finally { conn.disconnect(); }
  }
}
