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
  static final String AUTO = "Automático";
  static final String[] ENGINES = {"yt-dlp", "NewPipe", AUTO};
  private static boolean enginePrepared;

  public static synchronized void init(Context c) throws Exception {
    YoutubeDL.getInstance().init(c.getApplicationContext());
    if (!enginePrepared) {
      android.content.SharedPreferences prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
      if (!BuildConfig.BUNDLED_ENGINE.equals(prefs.getString("bundledEngineInstalled", ""))) {
        File binary = new File(c.getNoBackupFilesDir(), "youtubedl-android/yt-dlp/yt-dlp");
        // Compare the installed zipapp itself, including versions installed by the update button.
        String version = installedVersion(binary);
        if (version.compareTo(BuildConfig.BUNDLED_ENGINE) < 0) {
          File tmp = File.createTempFile("engine-", ".tmp", binary.getParentFile());
          try {
            try (java.io.InputStream in = c.getResources().openRawResource(R.raw.ytdlp);
                 java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) { Io.copy(in, out); }
            java.nio.file.Files.move(tmp.toPath(), binary.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
          } finally { tmp.delete(); }
        }
        prefs.edit().putString("bundledEngineInstalled", BuildConfig.BUNDLED_ENGINE).apply();
      }
      enginePrepared = true;
    }
    FFmpeg.getInstance().init(c.getApplicationContext());
  }

  static String installedVersion(File binary) {
    try (java.util.zip.ZipFile archive = new java.util.zip.ZipFile(binary)) {
      java.util.zip.ZipEntry entry = archive.getEntry("yt_dlp/version.py");
      if (entry == null) return "";
      try (java.io.InputStream in = archive.getInputStream(entry)) {
        String text = new String(Io.read(in), java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher found = java.util.regex.Pattern.compile("__version__ = ['\"]([0-9.]+)['\"]").matcher(text);
        return found.find() ? found.group(1) : "";
      }
    } catch (java.io.IOException ignored) { return ""; }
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
    if (t.directAudio()) {
      init(c);
      extractAudio(t.source, destination, format, quality, processId, callback);
      return;
    }
    String engine = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("downloadEngine", "yt-dlp");
    downloadWith(c, engine, t.source.isEmpty() ? t.uri : t.source, destination, format, quality, processId, callback);
  }

  static String downloadWith(Context c, String engine, String source, File destination, String format, String quality,
      String processId, kotlin.jvm.functions.Function3<Float, Long, String, kotlin.Unit> callback) throws Exception {
    init(c);
    if (!validSource(source))
      throw new IllegalArgumentException("Use um link do YouTube Music.");
    if (AUTO.equals(engine)) {
      File staging = java.nio.file.Files.createTempDirectory(destination.getParentFile().toPath(), "auto-").toFile();
      try {
        File attempt = new File(staging, destination.getName());
        try {
          extractAudio(source, attempt, format, quality, processId, callback);
        } catch (com.yausername.youtubedl_android.YoutubeDL.CanceledException cancelled) {
          throw cancelled;
        } catch (Exception failed) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
          return downloadWith(c, "NewPipe", source, destination, format, quality, processId, callback);
        }
        if (!attempt.renameTo(destination)) throw new java.io.IOException("Não foi possível salvar o áudio.");
        return "yt-dlp";
      } finally {
        File[] files = staging.listFiles();
        if (files != null) for (File file : files) file.delete();
        staging.delete();
      }
    }
    if ("NewPipe".equals(engine)) {
      Stream stream = MusicCatalog.stream(source);
      source = stream.url;
    }
    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    extractAudio(source, destination, format, quality, processId, callback);
    return engine;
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
    if (source.startsWith("https://upload.wikimedia.org/")) r.addOption("--user-agent", MusicCatalog.USER_AGENT);
    YoutubeDL.getInstance().execute(r, processId, callback);
    if (!destination.isFile() || destination.length() == 0)
      throw new IllegalStateException("O download do áudio ficou incompleto.");
  }
}
