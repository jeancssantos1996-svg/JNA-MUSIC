package io.github.rootscripts.riff;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class Artwork {
  public static void keepOffline(android.content.Context context, Track track) {
    if (!track.artwork.startsWith("https://")) return;
    Bitmap full = cache.get(track.id + "|" + track.artwork + "|full");
    if (full != null) {
      java.io.File folder = new java.io.File(context.getFilesDir(), "artwork");
      folder.mkdirs();
      java.io.File file = new java.io.File(folder, track.id.replaceAll("[^a-zA-Z0-9_-]", "_") + ".jpg");
      try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
        if (full.compress(Bitmap.CompressFormat.JPEG, 94, out)) {
          track.artwork = Uri.fromFile(file).toString();
          return;
        }
      } catch (java.io.IOException ignored) { }
    }
    HttpURLConnection connection = null;
    try {
      connection = (HttpURLConnection) new URL(track.artwork).openConnection();
      connection.setConnectTimeout(8000);
      connection.setReadTimeout(8000);
      java.io.File folder = new java.io.File(context.getFilesDir(), "artwork");
      folder.mkdirs();
      java.io.File file =
          new java.io.File(folder, track.id.replaceAll("[^a-zA-Z0-9_-]", "_") + ".jpg");
      try (InputStream in = connection.getInputStream();
          java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
        Io.copy(in, out);
      }
      track.artwork = Uri.fromFile(file).toString();
    } catch (Exception ignored) {
    } finally {
      if (connection != null) connection.disconnect();
    }
  }

  private static final LruCache<String, Bitmap> cache =
      new LruCache<>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap bitmap) {
          return bitmap.getByteCount();
        }
      };

  public static void load(ImageView view, Track track) {
    load(view, track, false);
  }

  public static void load(ImageView view, Track track, boolean full) {
    String original = track.artwork;
    String key = track.id + "|" + original + (full ? "|full" : "|thumb");
    view.setTag(key);
    view.setImageResource(R.mipmap.ic_launcher);
    view.setScaleType(ImageView.ScaleType.FIT_CENTER);
    view.setPadding(10, 10, 10, 10);
    view.setBackgroundColor(Color.rgb(16, 16, 16));
    Bitmap cached = cache.get(key);
    if (cached != null) { set(view, cached); return; }
    RiffApplication.IO.execute(() -> {
      java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
      if (full && original.startsWith("https://")) {
        String host = Uri.parse(original).getHost();
        if (host != null && (host.endsWith(".ggpht.com") || host.endsWith(".googleusercontent.com")))
          candidates.add(original.replaceFirst("=w[0-9]+-h[0-9]+", "=w1200-h1200"));
        if (track.id.matches("yt_[A-Za-z0-9_-]{11}")) {
          String prefix = "https://i.ytimg.com/vi/" + track.id.substring(3) + "/";
          candidates.add(prefix + "maxresdefault.jpg");
          candidates.add(prefix + "hqdefault.jpg");
        }
      }
      candidates.add(original);
      for (String candidate : candidates) {
        if (!key.equals(view.getTag())) return;
        try {
          Bitmap image = read(view.getContext(), candidate, full ? 1280 : 192);
          if (image == null) continue;
          cache.put(key, image);
          view.post(() -> { if (key.equals(view.getTag())) set(view, image); });
          return;
        } catch (Exception ignored) { }
      }
    });
  }

  private static Bitmap read(android.content.Context context, String source, int pixels) throws Exception {
    HttpURLConnection conn = null;
    try {
      InputStream input;
      if (source.startsWith("https://")) {
        conn = (HttpURLConnection)new URL(source).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(8000);
        input = conn.getInputStream();
      } else if (source.startsWith("file:") || source.startsWith("content:"))
        input = context.getContentResolver().openInputStream(Uri.parse(source));
      else return null;
      if (input == null) return null;
      try (InputStream in = input; java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
        byte[] buffer = new byte[16384];
        int count;
        while ((count = in.read(buffer)) != -1) {
          if (out.size() + count > 12 * 1024 * 1024) return null;
          out.write(buffer, 0, count);
        }
        byte[] data = out.toByteArray();
        BitmapFactory.Options opt = new BitmapFactory.Options();
        opt.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, opt);
        opt.inJustDecodeBounds = false;
        opt.inSampleSize = 1;
        while (Math.max(opt.outWidth, opt.outHeight) / opt.inSampleSize > pixels * 2)
          opt.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opt);
      }
    } finally { if (conn != null) conn.disconnect(); }
  }

  private static void set(ImageView view, Bitmap image) {
    view.setPadding(0, 0, 0, 0);
    view.setScaleType(ImageView.ScaleType.CENTER_CROP);
    view.setImageBitmap(image);
  }
}
