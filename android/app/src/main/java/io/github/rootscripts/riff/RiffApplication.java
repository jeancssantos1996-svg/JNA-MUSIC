package io.github.rootscripts.riff;

import android.app.Application;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RiffApplication extends Application {
  public static final ExecutorService IO = Executors.newFixedThreadPool(3);

  static final ExecutorService SEARCH = Executors.newFixedThreadPool(2);
  static final ExecutorService PLAYBACK = Executors.newSingleThreadExecutor();

  @Override
  public void onCreate() {
    super.onCreate();
    MusicCatalog.init();
    Library.get(this);
  }
}
