package io.github.rootscripts.riff;

import static org.junit.Assert.*;
import android.content.Context;
import android.os.SystemClock;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class CatalogPlaybackTest {
  @Test public void youtubeSearchAndPlayback() throws Exception { check(false); }
  @Test public void deezerSearchAndPlayback() throws Exception { check(true); }

  @Test public void playlistTrackLyrics() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    Track track = new Track("test_lyrics_arde", "Arde Outra Vez", "Thalles Roberto", "");
    assertFalse("Nenhuma letra encontrada", Lyrics.get(context, track, true).isBlank());
  }

  @Test public void alternateLyricsProvider() throws Exception {
    Track track = new Track("test_lyrics_alternative", "Arde Outra Vez", "Thalles Roberto", "");
    assertFalse("A segunda fonte não retornou letra para esta faixa", Lyrics.alternative(track).isBlank());
  }

  @Test public void deezerBeyondTwenty() throws Exception {
    MusicCatalog.Result first = MusicCatalog.firstPage("Daft Punk", true);
    assertNotNull(first.next);
    java.util.Set<String> ids = new java.util.HashSet<>();
    for (Track track : first.tracks) ids.add(track.id);
    for (Track track : first.next.load().tracks) ids.add(track.id);
    assertTrue(ids.size() > 20);
  }

  @Test public void youtubeBeyondTwenty() throws Exception {
    MusicCatalog.Result current = MusicCatalog.firstPage("Tz da Coronel", false);
    java.util.Set<String> ids = new java.util.HashSet<>();
    for (int i = 0; i < 4; i++) {
      for (Track track : current.tracks) ids.add(track.id);
      if (ids.size() > 20 || current.next == null) break;
      current = current.next.load();
    }
    assertTrue("Distinct YouTube results: " + ids.size(), ids.size() > 20);
  }

  @Test public void downloadAndConvertOpenSample() throws Exception {
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    Online.init(c);
    String source = "https://raw.githubusercontent.com/mdn/webaudio-examples/main/audio-param/viper.ogg";
    java.io.File out = java.io.File.createTempFile("probe", ".mp3", c.getCacheDir());
    assertTrue(out.delete());
    try {
      Online.extractAudio(source, out, "mp3", "192K", "probe-selection", (pct, eta, line) -> kotlin.Unit.INSTANCE);
      android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever();
      try {
        reader.setDataSource(out.getPath());
        assertEquals("audio/mpeg", reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
        assertTrue(Long.parseLong(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)) > 500);
      } finally { reader.release(); }
    } finally { out.delete(); }
  }

  @Test public void downloadUserTrack() throws Exception {
    Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    List<Track> hits = MusicCatalog.search("Não Temos Medo Tz da Coronel", false);
    assertFalse(hits.isEmpty());
    java.io.File dir = new java.io.File(c.getCacheDir(), "probe");
    dir.mkdirs();
    java.io.File out = new java.io.File(dir, "song.m4a");
    try {
      Online.download(c, hits.get(0), out, "m4a", "0", "probe-song", (pct, eta, line) -> kotlin.Unit.INSTANCE);
      assertTrue(out.length() > 1024);
    } finally { out.delete(); }
  }

  @Test public void youtubeOfficialPlayer() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    java.util.List<Track> tracks = MusicCatalog.search("Daft Punk One More Time", false);
    assertFalse("No YouTube results for embedded playback", tracks.isEmpty());
    android.content.Intent intent = new android.content.Intent(context, YoutubePlayback.class)
        .setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("id", tracks.get(0).id.substring(3));
    android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    YoutubePlayback activity = (YoutubePlayback)instrumentation.startActivitySync(intent);
    AtomicReference<String> result = new AtomicReference<>("");
    try {
      for (int i = 0; i < 40; i++) {
        instrumentation.runOnMainSync(() -> {
          android.view.ViewGroup root = activity.findViewById(android.R.id.content);
          android.webkit.WebView web = (android.webkit.WebView)((android.view.ViewGroup)root.getChildAt(0)).getChildAt(0);
          web.evaluateJavascript("typeof yt !== 'undefined' && yt.getCurrentTime ? [document.title,yt.getCurrentTime()].join(':') : document.title", result::set);
        });
        SystemClock.sleep(1000);
        if (result.get().matches(".*Tocando:[1-9][0-9]*.*")) return;
        if (result.get().contains("Erro")) break;
      }
      fail("Official YouTube player: " + result.get());
    } finally { instrumentation.runOnMainSync(activity::finish); }
  }

  private void check(boolean deezer) throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    List<Track> tracks = MusicCatalog.search("Daft Punk One More Time", deezer);
    assertFalse("No catalog results", tracks.isEmpty());
    Track track = tracks.get(0);
    android.util.Log.i("CatalogProbe", "Selected " + track.title + " " + track.id);
    AtomicReference<ExoPlayer> player = new AtomicReference<>();
    AtomicReference<PlaybackException> failure = new AtomicReference<>();
    CountDownLatch started = new CountDownLatch(1);
    Runnable release = () -> player.get().release();
    try {
      InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
        ExoPlayer p = new ExoPlayer.Builder(context).build();
        player.set(p);
        p.addListener(new Player.Listener() {
          @Override public void onIsPlayingChanged(boolean playing) { if (playing) started.countDown(); }
          @Override public void onPlayerError(PlaybackException e) { failure.set(e); started.countDown(); }
        });
        p.setMediaSource(new OnlineMediaSource(context, track.mediaItem()));
        p.prepare();
        p.play();
      });
      assertTrue("No playback within one minute", started.await(60, TimeUnit.SECONDS));
      if (failure.get() != null) throw failure.get();
      SystemClock.sleep(1800);
      InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
          assertTrue("Playback position did not advance", player.get().getCurrentPosition() > 500));
    } finally {
      if (player.get() != null) InstrumentationRegistry.getInstrumentation().runOnMainSync(release);
    }
  }
}
