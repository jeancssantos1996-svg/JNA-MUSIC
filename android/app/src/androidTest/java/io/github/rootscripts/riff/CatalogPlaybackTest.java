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
