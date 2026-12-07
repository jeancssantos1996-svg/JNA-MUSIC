package io.github.rootscripts.riff;

import android.content.Context;
import android.net.Uri;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class Online {
  public static synchronized void init(Context c) throws Exception {
    YoutubeDL.getInstance().init(c.getApplicationContext());
    FFmpeg.getInstance().init(c.getApplicationContext());
  }

  private static YoutubeDLRequest request(String url) {
    return new YoutubeDLRequest(url)
        .addOption("--no-playlist")
        .addOption("--socket-timeout", 15)
        .addOption("--retries", 1)
        .addOption("--extractor-retries", 1)
        .addOption("--no-warnings");
  }

  public static boolean validSource(String value) {
    try {
      Uri u = Uri.parse(value);
      String host = u.getHost();
      return "https".equals(u.getScheme())
          && host != null
          && (host.equals("youtu.be")
              || host.equals("youtube.com")
              || host.endsWith(".youtube.com"));
    } catch (Exception e) {
      return false;
    }
  }

  public static final class Stream {
    public String url;
    public boolean hls;
    public Map<String, String> headers = new HashMap<>();
    public long time = System.currentTimeMillis();
  }

  public static void download(
      Context c,
      Track t,
      File destination,
      String format,
      String quality,
      String processId,
      kotlin.jvm.functions.Function3<Float, Long, String, kotlin.Unit> callback)
      throws Exception {
    String engine = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("downloadEngine", "yt-dlp");
    downloadWith(c, engine, t.source.isEmpty() ? t.uri : t.source, destination, format, quality, processId, callback);
  }

  static void downloadWith(Context c, String engine, String source, File destination, String format, String quality,
      String processId, kotlin.jvm.functions.Function3<Float, Long, String, kotlin.Unit> callback) throws Exception {
    init(c);
    if (!validSource(source))
      throw new IllegalArgumentException("Use um link do YouTube Music.");
    if ("NewPipe".equals(engine)) {
      Stream stream = MusicCatalog.stream(source);
      source = stream.url;
    }
    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    extractAudio(source, destination, format, quality, processId, callback);
  }

  static void extractAudio(String source, File destination, String format, String quality,
      String processId, kotlin.jvm.functions.Function3<Float, Long, String, kotlin.Unit> callback)
      throws Exception {
    YoutubeDLRequest r =
        request(source)
            .addOption("-f", "bestaudio/best")
            .addOption("-x")
            .addOption("--audio-format", format)
            .addOption("--audio-quality", quality)
            .addOption("--no-mtime")
            .addOption("--newline")
            .addOption("--add-metadata")
            .addOption(
                "-o",
                destination
                        .getAbsolutePath()
                        .substring(0, destination.getAbsolutePath().lastIndexOf('.'))
                    + ".%(ext)s");
    YoutubeDL.getInstance().execute(r, processId, callback);
    if (!destination.isFile() || destination.length() == 0)
      throw new IllegalStateException("O download do áudio ficou incompleto.");
  }
}
