package io.github.rootscripts.riff;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;

public final class YoutubePlayback extends Activity {
  private WebView player;
  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    String id = getIntent().getStringExtra("id");
    if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) { finish(); return; }
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    player = new WebView(this);
    player.setWebChromeClient(new WebChromeClient());
    player.getSettings().setJavaScriptEnabled(true);
    player.getSettings().setDomStorageEnabled(true);
    player.getSettings().setAllowFileAccess(false);
    player.getSettings().setAllowContentAccess(false);
    String origin = "https://" + getPackageName();
    String html = "<meta name='viewport' content='width=device-width,initial-scale=1'><body style='background:black;margin:0'>"
        + "<iframe style='border:0;width:100%;height:100vh' allow='autoplay; encrypted-media' src='https://www.youtube.com/embed/"
        + id + "?playsinline=1&amp;origin=" + origin + "'></iframe>";
    player.loadDataWithBaseURL(origin + "/", html, "text/html", "UTF-8", null);
    page.addView(player, new LinearLayout.LayoutParams(-1, 0, 1));
    Button official = new Button(this);
    official.setText("Abrir no YouTube Music");
    official.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW,
        Uri.parse("https://music.youtube.com/watch?v=" + id))));
    page.addView(official);
    setContentView(page);
  }
  @Override protected void onPause() { if (player != null) player.onPause(); super.onPause(); }
  @Override protected void onResume() { super.onResume(); if (player != null) player.onResume(); }
  @Override protected void onDestroy() { if (player != null) { ((LinearLayout)player.getParent()).removeView(player); player.destroy(); } super.onDestroy(); }
}
