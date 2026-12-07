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
    init(c);
    String source = t.source.isEmpty() ? t.uri : t.source;
    if (!validSource(source))
      throw new IllegalArgumentException("Use um link do YouTube Music.");
    Stream stream = null;
    try {
      stream = MusicCatalog.stream(source);
    } catch (Exception unavailable) {
      android.util.Log.i("JNA Music", "Fluxo do player indisponível para download", unavailable);
    }
    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    if (stream != null && !stream.hls) {
      try {
        saveStream(c, stream, destination, format, quality, callback);
        return;
      } catch (androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException expired) {
        if (expired.responseCode != 403 && expired.responseCode != 410) throw expired;
        MusicCatalog.expire(source);
        stream = MusicCatalog.stream(source);
        if (!stream.hls) {
          saveStream(c, stream, destination, format, quality, callback);
          return;
        }
      }
    }
    YoutubeDLRequest r =
        request(stream == null ? source : stream.url)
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
  @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
  static void saveStream(Context c, Stream stream, File destination, String format, String quality,
      kotlin.jvm.functions.Function3<Float, Long, String, kotlin.Unit> callback) throws Exception {
    File raw = File.createTempFile("audio-", ".part", c.getCacheDir());
    File encoded = File.createTempFile("convert-", "." + format, destination.getParentFile());
    androidx.media3.datasource.DefaultHttpDataSource data = new androidx.media3.datasource.DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15000).setReadTimeoutMs(20000).setDefaultRequestProperties(stream.headers).createDataSource();
    Process encoder = null;
    try {
      long length = data.open(new androidx.media3.datasource.DataSpec(Uri.parse(stream.url)));
      long received = 0, lastReport = 0;
      try (java.io.FileOutputStream output = new java.io.FileOutputStream(raw)) {
        byte[] buffer = new byte[65536];
        int count;
        while ((count = data.read(buffer, 0, buffer.length)) != -1) {
          if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
          output.write(buffer, 0, count);
          received += count;
          long now = android.os.SystemClock.elapsedRealtime();
          if (now - lastReport >= 200) {
            callback.invoke(length > 0 ? Math.min(94f, received * 95f / length) : -1f, 0L, "");
            lastReport = now;
          }
        }
      }
      if (received == 0 || (length > 0 && received != length))
        throw new java.io.IOException("O arquivo de áudio ficou incompleto.");
      callback.invoke(95f, 0L, "");
      String codec;
      switch (format) {
        case "m4a": codec = "aac"; break;
        case "mp3": codec = "libmp3lame"; break;
        case "opus": codec = "libopus"; break;
        case "wav": codec = "pcm_s16le"; break;
        case "flac": codec = "flac"; break;
        default: throw new IllegalArgumentException("Formato de áudio desconhecido");
      }
      List<String> args = new ArrayList<>(List.of(new File(c.getApplicationInfo().nativeLibraryDir, "libffmpeg.so").getAbsolutePath(),
          "-nostdin", "-hide_banner", "-loglevel", "error", "-y", "-i", raw.getAbsolutePath(), "-vn", "-c:a", codec));
      if (!format.equals("wav") && !format.equals("flac")) {
        args.add("-b:a");
        args.add(quality.equals("0") ? "192k" : quality);
      }
      args.add(encoded.getAbsolutePath());
      encoder = Editor.startFfmpeg(c, args);
      if (!encoder.waitFor(10, java.util.concurrent.TimeUnit.MINUTES) || encoder.exitValue() != 0 || encoded.length() == 0)
        throw new java.io.IOException("Não foi possível converter o áudio para " + format);
      if (!encoded.renameTo(destination)) throw new java.io.IOException("Não foi possível salvar o arquivo.");
      callback.invoke(99f, 0L, "");
    } finally {
      if (encoder != null && encoder.isAlive()) encoder.destroyForcibly();
      try { data.close(); } finally { raw.delete(); encoded.delete(); }
    }
  }
}
