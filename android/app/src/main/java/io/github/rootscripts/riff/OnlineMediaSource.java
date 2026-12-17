package io.github.rootscripts.riff;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Timeline;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.source.BaseMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaPeriod;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.upstream.Allocator;
import java.io.IOException;

/** Resolves each online item asynchronously before choosing progressive or HLS playback. */
@androidx.media3.common.util.UnstableApi
final class OnlineMediaSource extends BaseMediaSource implements MediaSource.MediaSourceCaller {
  private final Context context;
  private final MediaItem original;
  private MediaSource delegate;
  private IOException error;
  private int generation;

  OnlineMediaSource(Context c, MediaItem item) {
    context = c.getApplicationContext();
    original = item;
  }

  @Override
  public MediaItem getMediaItem() {
    return original;
  }

  @Override
  protected void prepareSourceInternal(TransferListener listener) {
    Handler playback = new Handler(Looper.myLooper());
    int request = ++generation;
    RiffApplication.PLAYBACK.execute(
        () -> {
          try {
            Track track = Library.get(context).find(original.mediaId);
            MediaItem resolved;
            DefaultHttpDataSource.Factory http =
                new DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(20000)
                    .setReadTimeoutMs(30000);
            if (track != null && track.offline()) resolved = track.mediaItem();
            else {
              Online.Stream stream =
                  resolve(original.localConfiguration.uri.getQueryParameter("url"));
              http.setDefaultRequestProperties(stream.headers);
              for (java.util.Map.Entry<String, String> h : stream.headers.entrySet())
                if ("User-Agent".equalsIgnoreCase(h.getKey())) http.setUserAgent(h.getValue());
              MediaItem.Builder builder = original.buildUpon().setUri(Uri.parse(stream.url));
              if (stream.hls) builder.setMimeType(MimeTypes.APPLICATION_M3U8);
              resolved = builder.build();
            }
            MediaItem item = resolved;
            playback.post(
                () -> {
                  if (request != generation) return;
                  delegate =
                      new DefaultMediaSourceFactory(new DefaultDataSource.Factory(context, http))
                          .createMediaSource(item);
                  delegate.prepareSource(this, listener, getPlayerId());
                });
          } catch (Exception e) {
            playback.post(
                () -> {
                  if (request == generation) {
                    error = new IOException("Falha ao carregar o áudio: " + e.getMessage(), e);
                  }
                });
          }
        });
  }

  // Use the configured extraction engine for playback, not just downloads.
  private Online.Stream resolve(String source) throws Exception {
    if (!Online.validSource(source)) throw new IOException("Fonte de áudio inválida.");
    String engine = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        .getString("downloadEngine", "yt-dlp");
    if ("NewPipe".equals(engine)) {
      MusicCatalog.expire(source);
      return MusicCatalog.stream(source);
    }
    Online.init(context);
    com.yausername.youtubedl_android.YoutubeDLRequest request =
        new com.yausername.youtubedl_android.YoutubeDLRequest(source)
            .addOption("--no-playlist")
            .addOption("--socket-timeout", 15)
            .addOption("--retries", 1)
            .addOption("--no-warnings")
            .addOption("-f", "bestaudio[protocol=https]/bestaudio[protocol=http]/bestaudio")
            .addOption("--dump-single-json")
            .addOption("--skip-download");
    String output = com.yausername.youtubedl_android.YoutubeDL.getInstance()
        .execute(request).getOut();
    org.json.JSONObject info = new org.json.JSONObject(output.trim());
    Online.Stream stream = new Online.Stream();
    stream.url = info.optString("url");
    if (!stream.url.startsWith("https://"))
      throw new IOException("O extrator não retornou um endereço HTTPS de áudio.");
    stream.hls = info.optString("protocol").startsWith("m3u8");
    org.json.JSONObject headers = info.optJSONObject("http_headers");
    if (headers != null) {
      java.util.Iterator<String> keys = headers.keys();
      while (keys.hasNext()) {
        String key = keys.next();
        stream.headers.put(key, headers.getString(key));
      }
    }
    return stream;
  }

  @Override
  public void maybeThrowSourceInfoRefreshError() throws IOException {
    if (error != null) throw error;
    if (delegate != null) delegate.maybeThrowSourceInfoRefreshError();
  }

  @Override
  public void onSourceInfoRefreshed(MediaSource source, Timeline timeline) {
    refreshSourceInfo(timeline);
  }

  @Override
  public MediaPeriod createPeriod(MediaPeriodId id, Allocator allocator, long positionUs) {
    return delegate.createPeriod(id, allocator, positionUs);
  }

  @Override
  public void releasePeriod(MediaPeriod period) {
    if (delegate != null) delegate.releasePeriod(period);
  }

  @Override
  protected void releaseSourceInternal() {
    generation++;
    if (delegate != null) delegate.releaseSource(this);
    delegate = null;
    error = null;
  }
}
