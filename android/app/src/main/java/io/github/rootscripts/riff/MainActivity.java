package io.github.rootscripts.riff;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionToken;
import com.google.common.util.concurrent.ListenableFuture;
import com.yausername.youtubedl_android.YoutubeDL;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class MainActivity extends Activity {
  private static final int BG = Color.BLACK,
      SURFACE = 0xff101010,
      HIGH = 0xff242424,
      TEXT = Color.WHITE,
      MUTED = 0xffe0e0e0;
  private static final int accent = Color.WHITE;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private Library library;
  private SharedPreferences settings;
  MediaController controller;
  private ListenableFuture<MediaController> controllerFuture;
  private LinearLayout root, mini, nav;
  private FrameLayout body;
  private TextView miniTitle, miniArtist, downloadStatus;
  private Icon miniPlay;
  private ImageView miniArt;
  private int tab = 0, homeFilter = 0, searchPlatform = 0;
  private String query = "", searchMessage = "Busque uma música, artista ou cole um link.";
  private List<Track> results = new ArrayList<>(), visibleTracks = new ArrayList<>();
  private final AtomicInteger searchGeneration = new AtomicInteger();
  private java.util.concurrent.Future<?> searchTask;
  private String searchProcess;
  private MusicCatalog.NextPage nextPage;
  private boolean loadingMore, pageFailed;
  private TextView searchSummary;
  private final android.util.LruCache<String, MusicCatalog.Result> searchCache = new android.util.LruCache<>(24);

  private void cancelSearch() {
    nextPage = null;
    loadingMore = false;
    pageFailed = false;
    if (searchProcess == null) return;
    searchProcess = null;
    if (searchTask != null) searchTask.cancel(true);
  }
  private boolean searching, receiverRegistered, visible;
  private Library.Playlist selectedPlaylist;
  private String selectedAlbum;
  private Track exportTrack, lrcTrack;
  private Dialog playerDialog, lyricsDialog;
  private SeekBar playerSeek;
  private TextView playerTitle, playerArtist, playerPosition, playerDuration, repeatLabel;
  private ImageView playerArt;
  private Icon playerPlay, playerLike, playerShuffle, playerRepeat;
  private String renderedTrack = "";
  private List<Lyrics.Line> lyricLines = new ArrayList<>();
  private List<TextView> lyricViews = new ArrayList<>();
  private ScrollView lyricsScroll;
  private int lastLyric = -1;
  private String exportPlaylistId;
  private boolean seeking;
  private FrameLayout saveButton;
  private ProgressBar saveProgress;
  private ListView trackList;

  private void refreshTransfers() {
    if (trackList == null) return;
    for (int i = 0; i < trackList.getChildCount(); i++) {
      Object tag = trackList.getChildAt(i).getTag();
      if (tag instanceof TransferRow) ((TransferRow) tag).refresh();
    }
  }

  private final class TransferRow {
    final Track track;
    final View check;
    final TextView caption;
    final ProgressBar bar;
    Integer last;
    TransferRow(Track track, LinearLayout labels, LinearLayout row) {
      this.track = track;
      TextView badge = text("✔", 12, Color.BLACK, true);
      badge.setGravity(Gravity.CENTER);
      android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
      circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
      circle.setColor(0xff1ed760);
      badge.setBackground(circle);
      badge.setContentDescription("Disponível sem internet");
      row.addView(badge, size(20, 20));
      check = badge;
      caption = text("", 12, TEXT, false);
      labels.addView(caption);
      bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
      bar.setProgressTintList(ColorStateList.valueOf(DOWNLOAD_BLUE));
      bar.setIndeterminateTintList(ColorStateList.valueOf(DOWNLOAD_BLUE));
      labels.addView(bar, size(-1, 6));
      refresh();
    }
    void refresh() {
      Integer percent = DownloadService.progress.get(track.id);
      int state = percent == null ? -3 : percent;
      if (last != null && last == state) return;
      last = state;
      Track local = preferred(track);
      String path = local.uri.startsWith("file:") ? Uri.parse(local.uri).getPath() : null;
      boolean saved = local.offline() && (path == null || new File(path).isFile());
      check.setVisibility(saved ? View.VISIBLE : View.GONE);
      boolean pending = !saved && percent != null;
      caption.setVisibility(pending ? View.VISIBLE : View.GONE);
      bar.setVisibility(pending && state != DownloadService.QUEUED ? View.VISIBLE : View.GONE);
      if (pending) {
        caption.setText(state == DownloadService.QUEUED ? "Na fila" : state < 0 ? "Preparando…" : "Baixando · " + state + "%");
        bar.setIndeterminate(state < 0);
        if (state >= 0) bar.setProgress(state);
      }
    }
  }
  private static final int DOWNLOAD_BLUE = 0xff369bff;
  private final BroadcastReceiver downloads =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          String message = intent.getStringExtra("message");
          if (downloadStatus != null) downloadStatus.setText(message);
          if (intent.getBooleanExtra("done", false)) {
            if (intent.getBooleanExtra("error", false)) error("Download", message);
            else toast(message);
            if (tab == 2 && trackList != null) {
              int first = trackList.getFirstVisiblePosition();
              View top = trackList.getChildAt(0);
              int offset = top == null ? 0 : top.getTop();
              renderPage();
              if (trackList != null) trackList.setSelectionFromTop(first, offset);
            } else if (tab == 0 || tab == 4) renderPage();
            else if (trackList != null) {
              for (int i = 0; i < trackList.getChildCount(); i++) {
                Object tag = trackList.getChildAt(i).getTag();
                if (tag instanceof TransferRow) ((TransferRow) tag).last = null;
              }
              refreshTransfers();
            }
          }
        }
      };
  private final Runnable ticker =
      new Runnable() {
        @Override
        public void run() {
          if (visible) {
            updatePlayback();
            refreshTransfers();
            handler.postDelayed(this, 500);
          }
        }
      };

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    library = Library.get(this);
    settings = getSharedPreferences("settings", MODE_PRIVATE);
    if (state != null) {
      exportPlaylistId = state.getString("exportPlaylistId");
      tab = state.getInt("tab");
      homeFilter = state.getInt("filter");
      query = state.getString("query", "");
      searchPlatform = state.getInt("musicPlatform", 0);
    }
    setup();
    SessionToken token = new SessionToken(this, new ComponentName(this, PlaybackService.class));
    controllerFuture = new MediaController.Builder(this, token).buildAsync();
    controllerFuture.addListener(
        () -> {
          try {
            controller = controllerFuture.get();
            controller.addListener(
                new Player.Listener() {
                  @Override
                  public void onEvents(Player player, Player.Events events) {
                    updatePlayback();
                  }

                  @Override
                  public void onPlayerError(PlaybackException e) {
                    Track track = current();
                    AlertDialog.Builder dialog = new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Não foi possível reproduzir a música")
                        .setMessage(e.getCause() == null ? e.getErrorCodeName() : DownloadService.friendly(e))
                        .setPositiveButton("Fechar", null);
                    if (track != null && !track.offline() && Online.validSource(track.source)) {
                      dialog.setNeutralButton("Player do YouTube", (v, w) ->
                          startActivity(new Intent(MainActivity.this, YoutubePlayback.class)
                              .putExtra("id", track.id.substring(3))));
                    }
                    dialog.show();
                  }
                });
            updatePlayback();
            handleIntent(getIntent());
          } catch (Exception e) {
            error("Reprodutor indisponível", DownloadService.friendly(e));
          }
        },
        this::runOnUiThread);
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    if (controller != null) handleIntent(intent);
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    state.putString("exportPlaylistId", exportPlaylistId);
    state.putInt("tab", tab);
    state.putInt("filter", homeFilter);
    state.putInt("musicPlatform", searchPlatform);
    state.putString("query", query);
    super.onSaveInstanceState(state);
  }

  @Override
  protected void onStart() {
    super.onStart();
    visible = true;
    IntentFilter filter = new IntentFilter(DownloadService.EVENT);
    androidx.core.content.ContextCompat.registerReceiver(
        this, downloads, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
    receiverRegistered = true;
    if (tab == 4) renderPage();
    handler.post(ticker);
  }

  @Override
  protected void onStop() {
    visible = false;
    handler.removeCallbacks(ticker);
    if (receiverRegistered) {
      unregisterReceiver(downloads);
      receiverRegistered = false;
    }
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    if (playerDialog != null) playerDialog.dismiss();
    if (lyricsDialog != null) lyricsDialog.dismiss();
    searchGeneration.incrementAndGet();
    cancelSearch();
    MediaController.releaseFuture(controllerFuture);
    super.onDestroy();
  }

  private void handleIntent(Intent intent) {
    if (Intent.ACTION_SEND.equals(intent.getAction())) {
      String value = intent.getStringExtra(Intent.EXTRA_TEXT);
      if (value != null) {
        java.util.regex.Matcher m =
            java.util.regex.Pattern.compile("https://[^\\s]+").matcher(value);
        if (m.find()) {
          query = m.group();
          searchPlatform = 0;
          tab = 1;
          renderPage();
          runSearch();
        }
      }
    } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null)
      importUris(List.of(intent.getData()));
  }

  private int dp(float v) {
    return Math.round(v * getResources().getDisplayMetrics().density);
  }

  private LinearLayout column() {
    LinearLayout v = new LinearLayout(this);
    v.setOrientation(LinearLayout.VERTICAL);
    return v;
  }

  private LinearLayout row() {
    LinearLayout v = new LinearLayout(this);
    v.setGravity(Gravity.CENTER_VERTICAL);
    return v;
  }

  private LinearLayout.LayoutParams size(int w, int h) {
    return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
  }

  private TextView text(String value, int sp, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(value);
    t.setTextSize(sp);
    t.setTextColor(color);
    t.setFontFeatureSettings("kern");
    if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    return t;
  }

  private void addSpace(LinearLayout parent, int height) {
    parent.addView(new View(this), size(1, height));
  }

  private GradientDrawable shape(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  private void rounded(View v, int color, int radius) {
    v.setBackground(shape(color, radius));
  }

  private void clickable(View v, int color, int radius, Runnable action) {
    v.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x33ffffff), shape(color, radius), shape(Color.WHITE, radius)));
    v.setOnClickListener(w -> action.run());
    v.setFocusable(true);
  }

  private TextView button(String label, boolean primary, Runnable action) {
    TextView b = text(label, 14, primary ? TEXT : accent, true);
    b.setGravity(Gravity.CENTER);
    b.setPadding(dp(20), dp(14), dp(20), dp(14));
    b.setMinHeight(dp(48));
    clickable(b, primary ? HIGH : SURFACE, 26, action);
    return b;
  }

  private FrameLayout iconButton(
      String icon, String label, int color, int background, int diameter, Runnable action) {
    FrameLayout box = new FrameLayout(this);
    Icon image = new Icon(this, icon, color);
    box.addView(image, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
    box.setContentDescription(label);
    clickable(box, background, diameter / 2, action);
    box.setLayoutParams(size(diameter, diameter));
    return box;
  }

  private void outline(ImageView image, int radius) {
    image.setClipToOutline(true);
    image.setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View v, Outline out) {
            out.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(radius));
          }
        });
  }

  private EditText input(String hint, String value) {
    EditText e = new EditText(this);
    e.setTextColor(TEXT);
    e.setHintTextColor(MUTED);
    e.setTextSize(15);
    e.setSingleLine(true);
    e.setHint(hint);
    e.setText(value);
    e.setPadding(dp(18), dp(12), dp(18), dp(12));
    e.setBackground(shape(HIGH, 18));
    return e;
  }

  private LinearLayout paddedColumn() {
    LinearLayout v = column();
    v.setPadding(dp(22), dp(22), dp(22), dp(24));
    return v;
  }

  private void setup() {
    getWindow().setStatusBarColor(BG);
    getWindow().setNavigationBarColor(BG);
    if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
    root = column();
    root.setBackgroundColor(BG);
    setContentView(root);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()),
                ime = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
          }
          return insets;
        });
    root.requestApplyInsets();
    body = new FrameLayout(this);
    root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    mini = row();
    mini.setPadding(dp(10), dp(8), dp(6), dp(8));
    clickable(mini, SURFACE, 20, this::showPlayer);
    LinearLayout.LayoutParams mp = size(-1, 72);
    mp.setMargins(dp(12), dp(5), dp(12), dp(5));
    root.addView(mini, mp);
    miniArt = new ImageView(this);
    outline(miniArt, 12);
    mini.addView(miniArt, size(48, 48));
    LinearLayout labels = column();
    labels.setPadding(dp(12), 0, dp(8), 0);
    miniTitle = text("Nenhuma música tocando", 14, TEXT, true);
    miniTitle.setSingleLine(true);
    miniTitle.setEllipsize(TextUtils.TruncateAt.END);
    miniArtist = text("Escolha uma música para começar", 12, MUTED, false);
    miniArtist.setSingleLine(true);
    labels.addView(miniTitle);
    addSpace(labels, 4);
    labels.addView(miniArtist);
    mini.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
    FrameLayout play =
        iconButton("play", "Reproduzir ou pausar", accent, Color.TRANSPARENT, 48, this::togglePlayback);
    miniPlay = (Icon) play.getChildAt(0);
    mini.addView(play);
    mini.addView(
        iconButton(
            "next",
            "Próxima música",
            TEXT,
            Color.TRANSPARENT,
            44,
            () -> {
              if (controller != null) controller.seekToNextMediaItem();
            }));
    mini.setVisibility(View.GONE);
    nav = row();
    nav.setPadding(dp(6), dp(5), dp(6), dp(4));
    root.addView(nav, size(-1, 72));
    renderNav();
    renderPage();
  }

  private void renderNav() {
    nav.removeAllViews();
    String[] names = {"Biblioteca", "Buscar", "Playlists", "Ajustes", "Baixadas"};
    String[] icons = {"library", "search", "playlist", "settings", "download"};
    for (int i = 0; i < names.length; i++) {
      int target = i;
      LinearLayout item = column();
      item.setGravity(Gravity.CENTER);
      FrameLayout pill = new FrameLayout(this);
      rounded(pill, i == tab ? HIGH : Color.TRANSPARENT, 18);
      pill.addView(
          new Icon(this, icons[i], i == tab ? accent : MUTED),
          new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
      item.addView(pill, size(60, 32));
      TextView label = text(names[i], 11, i == tab ? TEXT : MUTED, i == tab);
      label.setGravity(Gravity.CENTER);
      item.addView(label, size(-1, 22));
      clickable(
          item,
          Color.TRANSPARENT,
          18,
          () -> {
            tab = target;
            selectedPlaylist = null;
            selectedAlbum = null;
            renderNav();
            renderPage();
          });
      nav.addView(item, new LinearLayout.LayoutParams(0, -1, 1));
    }
  }

  private void renderPage() {
    if (isFinishing()) return;
    body.removeAllViews();
    trackList = null;
    downloadStatus = null;
    renderNav();
    if (tab == 0) renderHome();
    else if (tab == 1) renderSearch();
    else if (tab == 2) renderPlaylists();
    else if (tab == 4) renderDownloads();
    else renderSettings();
  }

  private LinearLayout heading(String eyebrow, String title) {
    LinearLayout h = column();
    TextView small = text(eyebrow.toUpperCase(Locale.ROOT), 11, accent, true);
    small.setLetterSpacing(0.14f);
    h.addView(small);
    addSpace(h, 7);
    h.addView(text(title, 32, TEXT, true));
    return h;
  }

  private void chips(
      LinearLayout parent, String[] labels, int selected, java.util.function.IntConsumer action) {
    LinearLayout r = row();
    boolean scroll = labels.length > 4;
    for (int i = 0; i < labels.length; i++) {
      int value = i;
      TextView chip = text(labels[i], 12, i == selected ? TEXT : MUTED, true);
      chip.setGravity(Gravity.CENTER);
      chip.setPadding(dp(scroll ? 12 : 2), dp(8), dp(scroll ? 12 : 2), dp(8));
      clickable(chip, i == selected ? HIGH : SURFACE, 20, () -> action.accept(value));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(scroll ? -2 : 0, dp(42), scroll ? 0 : 1);
      if (i > 0) p.leftMargin = dp(8);
      r.addView(chip, p);
    }
    if (scroll) {
      android.widget.HorizontalScrollView bar = new android.widget.HorizontalScrollView(this);
      bar.addView(r);
      parent.addView(bar, size(-1, 46));
      bar.post(() -> bar.scrollTo(Math.max(0, r.getChildAt(selected).getRight() - bar.getWidth()), 0));
    } else parent.addView(r, size(-1, 42));
  }

  private void renderHome() {
    LinearLayout header = paddedColumn();
    LinearLayout top = row();
    top.addView(
        heading("Sua coleção", selectedAlbum == null ? "Sua biblioteca" : selectedAlbum),
        new LinearLayout.LayoutParams(0, -2, 1));
    top.addView(
        iconButton(
            selectedAlbum == null ? "plus" : "back",
            selectedAlbum == null ? "Importar músicas" : "Voltar aos álbuns",
            accent,
            HIGH,
            48,
            () -> {
              if (selectedAlbum != null) {
                selectedAlbum = null;
                renderHomeFresh();
              } else importMenu();
            }));
    header.addView(top);
    addSpace(header, 24);
    List<Track> all = library.all();
    if (selectedAlbum == null) {
      LinearLayout hero = row();
      hero.setPadding(dp(22), dp(22), dp(16), dp(22));
      GradientDrawable gradient =
          new GradientDrawable(
              GradientDrawable.Orientation.TL_BR, new int[] {HIGH, SURFACE});
      gradient.setCornerRadius(dp(26));
      hero.setBackground(gradient);
      LinearLayout copy = column();
      copy.addView(text("Sua música.\nDo seu jeito.", 26, TEXT, true));
      addSpace(copy, 10);
      copy.addView(
          text(library.offline().size() + " músicas disponíveis sem internet", 12, MUTED, false));
      addSpace(copy, 16);
      copy.addView(
          button(
              all.isEmpty() ? "＋  Importar músicas" : "Ouvir em ordem aleatória",
              true,
              () -> {
                if (all.isEmpty()) importMenu();
                else play(all, 0, true);
              }),
          size(-2, 48));
      hero.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
      ImageView logo = new ImageView(this);
      logo.setImageResource(R.mipmap.ic_launcher);
      logo.setAlpha(.8f);
      hero.addView(logo, size(82, 100));
      header.addView(hero);
      addSpace(header, 22);
      chips(
          header,
          new String[] {"Todas", "Curtidas", "Álbuns"},
          homeFilter,
          i -> {
            homeFilter = i;
            selectedAlbum = null;
            renderHomeFresh();
          });
      addSpace(header, 22);
    }
    if (homeFilter == 2 && selectedAlbum == null) {
      Map<String, List<Track>> albums = new LinkedHashMap<>();
      for (Track t : all)
        if (t.offline())
          albums
              .computeIfAbsent(
                  t.album.isBlank() ? "Álbum desconhecido" : t.album, k -> new ArrayList<>())
              .add(t);
      for (Map.Entry<String, List<Track>> entry : albums.entrySet()) {
        LinearLayout card = row();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView art = new ImageView(this);
        outline(art, 12);
        Artwork.load(art, entry.getValue().get(0));
        card.addView(art, size(56, 56));
        LinearLayout copy = column();
        copy.setPadding(dp(14), 0, 0, 0);
        copy.addView(text(entry.getKey(), 16, TEXT, true));
        copy.addView(text(entry.getValue().size() + " músicas", 12, MUTED, false));
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        clickable(
            card,
            SURFACE,
            18,
            () -> {
              selectedAlbum = entry.getKey();
              renderHomeFresh();
            });
        header.addView(card, size(-1, 84));
        addSpace(header, 8);
      }
      if (albums.isEmpty())
        empty(header, "Seus álbuns", "Importe músicas com o nome do álbum para vê-las aqui.");
      body.addView(scroll(header));
      return;
    }
    List<Track> tracks = homeFilter == 1 ? library.favorites() : all;
    if (selectedAlbum != null) {
      tracks = new ArrayList<>();
      for (Track t : all)
        if ((t.album.isBlank() ? "Álbum desconhecido" : t.album).equals(selectedAlbum) && t.offline())
          tracks.add(t);
    }
    tracks.sort(Comparator.comparing(t -> t.title.toLowerCase(Locale.ROOT)));
    header.addView(
        text(
            (homeFilter == 1 ? "Músicas curtidas" : "Músicas") + "  ·  " + tracks.size(),
            16,
            TEXT,
            true));
    addSpace(header, 8);
    if (tracks.isEmpty())
      empty(
          header,
          homeFilter == 1 ? "Suas favoritas" : "Sua biblioteca está vazia",
          homeFilter == 1
              ? "Toque no coração de uma música para salvá-la aqui."
              : "Importe músicas do celular ou encontre uma faixa na aba Buscar.");
    showTracks(header, tracks);
  }

  private void renderHomeFresh() {
    body.removeAllViews();
    renderHome();
  }

  private void empty(LinearLayout target, String title, String subtitle) {
    addSpace(target, 25);
    Icon icon = new Icon(this, "music", accent);
    LinearLayout center = column();
    center.setGravity(Gravity.CENTER);
    center.addView(icon, size(42, 42));
    addSpace(center, 18);
    TextView a = text(title, 20, TEXT, true);
    a.setGravity(Gravity.CENTER);
    center.addView(a);
    addSpace(center, 9);
    TextView b = text(subtitle, 14, MUTED, false);
    b.setGravity(Gravity.CENTER);
    b.setLineSpacing(dp(5), 1);
    center.addView(b);
    addSpace(center, 24);
    target.addView(center, size(-1, -2));
  }

  private ScrollView scroll(View child) {
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.addView(child);
    return scroll;
  }

  private void showTracks(LinearLayout header, List<Track> tracks) {
    visibleTracks = new ArrayList<>(tracks);
    ListView list = new ListView(this);
    list.setDivider(null);
    list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    list.setClipToPadding(false);
    list.setPadding(0, 0, 0, dp(12));
    list.addHeaderView(header, null, false);
    BaseAdapter adapter = new BaseAdapter() {
          @Override
          public int getCount() {
            return tracks.size();
          }

          @Override
          public Track getItem(int i) {
            return tracks.get(i);
          }

          @Override
          public long getItemId(int i) {
            return getItem(i).id.hashCode();
          }

          @Override
          public View getView(int i, View old, ViewGroup parent) {
            return trackRow(getItem(i), tracks, i);
          }
        };
    if (tracks == results && tab == 1) {
      TextView footer = text("", 13, MUTED, false);
      footer.setGravity(Gravity.CENTER);
      footer.setPadding(0, dp(12), 0, dp(12));
      list.addFooterView(footer, null, false);
      Runnable more = () -> {
        if (nextPage == null || loadingMore || tracks != results || tab != 1) return;
        MusicCatalog.NextPage request = nextPage;
        int generation = searchGeneration.get();
        loadingMore = true;
        pageFailed = false;
        footer.setText("Carregando mais músicas…");
        RiffApplication.SEARCH.execute(() -> {
          try {
            MusicCatalog.Result page = request.load();
            runOnUiThread(() -> {
              if (generation != searchGeneration.get() || tracks != results || isDestroyed()) return;
              java.util.Set<String> seen = new java.util.HashSet<>();
              for (Track t : tracks) seen.add(t.id);
              for (Track t : page.tracks) if (seen.add(t.id)) tracks.add(t);
              loadingMore = false;
              nextPage = page.next;
              footer.setText(nextPage == null ? "Fim dos resultados" : "");
              searchMessage = tracks.size() + (" resultados · " + MusicCatalog.NAMES[searchPlatform]);
              if (searchSummary != null) searchSummary.setText(searchMessage);
              adapter.notifyDataSetChanged();
              if (tab == 1 && !list.isAttachedToWindow()) renderPage();
            });
          } catch (Exception failure) {
            runOnUiThread(() -> {
              if (generation != searchGeneration.get() || tracks != results || isDestroyed()) return;
              loadingMore = false;
              pageFailed = true;
              footer.setText("Falha ao carregar. Toque para tentar novamente.");
            });
          }
        });
      };
      if (pageFailed) footer.setText("Falha ao carregar. Toque para tentar novamente.");
      footer.setOnClickListener(v -> more.run());
      list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
        @Override public void onScrollStateChanged(android.widget.AbsListView v, int state) {}
        @Override public void onScroll(android.widget.AbsListView v, int first, int visible, int total) {
          if (visible > 0 && total > 0 && first + visible >= total - 3 && !pageFailed) more.run();
        }
      });
    }
    trackList = list;
    list.setAdapter(adapter);
    body.addView(list);
  }

  View trackRow(Track t, List<Track> queue, int index) {
    LinearLayout row = row();
    row.setPadding(dp(22), dp(7), dp(12), dp(7));
    ImageView art = new ImageView(this);
    outline(art, 14);
    Artwork.load(art, t);
    row.addView(art, size(54, 54));
    LinearLayout labels = column();
    labels.setPadding(dp(14), 0, dp(4), 0);
    TextView title = text(t.title, 15, TEXT, true);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    labels.addView(title);
    addSpace(labels, 5);
    String info =
        t.artist
            + "  ·  "
            + (t.offline() ? "Sem internet" : t.id.startsWith("ov_") ? "Openverse" : t.id.startsWith("fcc_") ? "freeCodeCamp" : t.id.startsWith("wc_") ? "Commons" : t.id.startsWith("dz_") ? "Fonte indisponível" : t.id.startsWith("yt_") ? "YouTube Music" : "On-line");
    TextView artist = text(info, 12, MUTED, false);
    artist.setSingleLine(true);
    artist.setEllipsize(TextUtils.TruncateAt.END);
    labels.addView(artist);
    row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
    row.setTag(new TransferRow(t, labels, row));
    if (t.duration > 0) {
      TextView time = text(time(t.duration), 11, MUTED, false);
      row.addView(time, size(38, -2));
    }
    row.addView(
        iconButton(
            "more", "Opções de " + t.title, MUTED, Color.TRANSPARENT, 48, () -> trackMenu(preferred(t))));
    clickable(row, Color.TRANSPARENT, 12, () -> play(queue, index, false));
    return row;
  }

  private void renderDownloads() {
    LinearLayout header = paddedColumn();
    List<Track> tracks = new ArrayList<>();
    for (Track track : library.offline()) {
      if (!track.source.isEmpty() && track.uri.startsWith("file:")) {
        String path = Uri.parse(track.uri).getPath();
        if (path != null && new File(path).isFile()) tracks.add(track);
      }
    }
    header.addView(heading("Para ouvir sem internet", "Baixadas"));
    addSpace(header, 16);
    if (tracks.isEmpty())
      empty(header, "Nenhuma música baixada", "Na aba Buscar, abra ⋮ ao lado da música e toque em Baixar para ouvir sem internet.");
    else header.addView(button("Reproduzir tudo", true, () -> play(tracks, 0, false)));
    showTracks(header, tracks);
  }

  private void renderSearch() {
    LinearLayout head = paddedColumn();
    head.addView(heading("Encontre sua próxima música favorita", "Buscar"));
    addSpace(head, 22);
    chips(
        head,
        MusicCatalog.NAMES,
        searchPlatform,
        i -> {
          searchPlatform = i;
          searchGeneration.incrementAndGet();
          searching = false;
          cancelSearch();
          results = new ArrayList<>();
          searchMessage = "Busque uma música, artista ou cole um link.";
          if (!query.trim().isEmpty()) runSearch();
          else renderPage();
        });
    addSpace(head, 16);
    LinearLayout search = row();
    EditText field = input("Música, artista ou link", query);
    field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    field.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int st, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int st, int before, int count) {
            query = s.toString();
          }

          @Override
          public void afterTextChanged(Editable e) {}
        });
    field.setOnEditorActionListener(
        (v, action, event) -> {
          if (action == EditorInfo.IME_ACTION_SEARCH) {
            hideKeyboard();
            runSearch();
            return true;
          }
          return false;
        });
    search.addView(field, new LinearLayout.LayoutParams(0, dp(54), 1));
    LinearLayout.LayoutParams p = size(50, 50);
    p.leftMargin = dp(10);
    search.addView(
        iconButton(
            "search",
            "Buscar músicas",
            TEXT,
            HIGH,
            50,
            () -> {
              hideKeyboard();
              runSearch();
            }),
        p);
    head.addView(search);
    addSpace(head, 20);
    TextView status = text(searching ? "Buscando músicas…" : searchMessage, 13, MUTED, false);
    searchSummary = status;
    status.setLineSpacing(dp(4), 1);
    head.addView(status);
    if (searching) {
      ProgressBar progress = new ProgressBar(this);
      head.addView(progress, size(36, 36));
    }
    addSpace(head, 12);
    if (searchPlatform == 0 && results.isEmpty() && !searching && !query.trim().isEmpty()) {
      head.addView(button("Buscar no site do YouTube Music", false, () -> {
        Uri url = new Uri.Builder().scheme("https").authority("music.youtube.com").path("/search")
            .appendQueryParameter("q", query.trim()).build();
        startActivity(new Intent(Intent.ACTION_VIEW, url));
      }));
    }
    if (results.isEmpty() && !searching)
      empty(
          head,
          "Encontre sua música",
          "Pesquise por música ou artista na fonte escolhida.");
    showTracks(head, results);
  }

  private void hideKeyboard() {
    View focused = getCurrentFocus();
    if (focused != null)
      getSystemService(InputMethodManager.class)
          .hideSoftInputFromWindow(focused.getWindowToken(), 0);
    body.clearFocus();
  }

  private void runSearch() {
    String value = query.trim();
    if (value.isEmpty()) return;
    if (value.startsWith("http") && !Online.validSource(value) && CatalogLinks.endpoint(value) == null) {
      error("Link incompatível", "Cole um link do YouTube Music ou um link completo de faixa do Spotify.");
      return;
    }
    cancelSearch();
    int generation = searchGeneration.incrementAndGet();
    int platform = searchPlatform;
    if (platform == 1) {
      results = new ArrayList<>();
      for (Track t : library.all())
        if ((t.title + " " + t.artist + " " + t.album)
            .toLowerCase(Locale.ROOT)
            .contains(value.toLowerCase(Locale.ROOT))) results.add(t);
      searching = false;
      searchMessage = results.size() + " músicas na sua biblioteca";
      renderPage();
      return;
    }
    String key = platform + "|" + value;
    MusicCatalog.Result cached = searchCache.get(key);
    if (cached != null) {
      results = new ArrayList<>(cached.tracks);
      nextPage = cached.next;
      searching = false;
      searchMessage = results.size() + " resultados";
      renderPage();
      return;
    }
    results = new ArrayList<>();
    searching = true;
    String process = "search-" + java.util.UUID.randomUUID();
    searchProcess = process;
    renderPage();
    searchTask = RiffApplication.SEARCH.submit(() -> {
      if (generation != searchGeneration.get()) return;
      try {
        MusicCatalog.Result page = MusicCatalog.firstPage(value, platform);
        List<Track> found = page.tracks;
        runOnUiThread(() -> {
          if (generation != searchGeneration.get() || isDestroyed()) return;
          searching = false;
          searchProcess = null;
          results = new ArrayList<>(found);
          nextPage = page.next;
          if (!found.isEmpty()) searchCache.put(key, page);
          searchMessage = found.size() + (" resultados · " + MusicCatalog.NAMES[platform]);
          if (tab == 1) renderPage();
        });
      } catch (Exception e) {
        runOnUiThread(() -> {
          if (generation != searchGeneration.get() || isDestroyed()) return;
          searching = false;
          searchProcess = null;
          searchMessage = "Falha na busca: " + DownloadService.friendly(e);
          if (tab == 1) renderPage();
        });
      }
    });
  }

  private void renderPlaylists() {
    if (selectedPlaylist != null) {
      Library.Playlist selected = selectedPlaylist;
      LinearLayout head = paddedColumn();
      LinearLayout top = row();
      top.addView(
          iconButton(
              "back",
              "Todas as playlists",
              accent,
              HIGH,
              48,
              () -> {
                selectedPlaylist = null;
                renderPage();
              }));
      LinearLayout copy = heading("Sua coleção", selected.name);
      copy.setPadding(dp(14), 0, 0, 0);
      top.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
      top.addView(
          iconButton(
              "more",
              "Opções da playlist",
              MUTED,
              Color.TRANSPARENT,
              48,
              () -> playlistMenu(selected)));
      head.addView(top);
      addSpace(head, 22);
      List<Track> tracks = library.contents(selected);
      LinearLayout actions = row();
      actions.addView(
          button("Reproduzir tudo", true, () -> play(tracks, 0, false)),
          new LinearLayout.LayoutParams(0, dp(48), 1));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
      p.leftMargin = dp(10);
      actions.addView(button("Adicionar músicas", false, () -> pickSongs(selected)), p);
      head.addView(actions);
      List<Track> pending = new ArrayList<>();
      int offline = 0, queued = 0;
      for (Track t : tracks) {
        if (t.offline()) offline++;
        else if (DownloadService.progress.containsKey(t.id)) queued++;
        else if (t.downloadable()) pending.add(t);
      }
      if (!pending.isEmpty()) {
        addSpace(head, 10);
        head.addView(button("Baixar playlist (" + pending.size() + ")", true,
            () -> chooseDownload(pending)));
      }
      if (offline > 0) {
        addSpace(head, 10);
        head.addView(button("Salvar na pasta do celular (" + offline + ")", false, () -> {
          exportPlaylistId = selected.id;
          startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 14);
        }));
      }
      if (queued > 0) head.addView(text(queued + " na fila de download", 12, MUTED, false));
      int unavailable = tracks.size() - offline - queued - pending.size();
      if (unavailable > 0) head.addView(text(unavailable + " sem download disponível", 12, MUTED, false));
      addSpace(head, 20);
      head.addView(text(tracks.size() + " músicas", 13, MUTED, false));
      if (tracks.isEmpty()) empty(head, "Sua playlist", "Adicione músicas para começar sua playlist.");
      showTracks(head, tracks);
      return;
    }
    LinearLayout head = paddedColumn();
    LinearLayout top = row();
    top.addView(
        heading("Suas seleções", "Playlists"), new LinearLayout.LayoutParams(0, -2, 1));
    top.addView(
        iconButton("plus", "Criar playlist", accent, HIGH, 48, () -> createPlaylist(null)));
    head.addView(top);
    addSpace(head, 26);
    for (Library.Playlist playlist : library.playlists()) {
      LinearLayout card = row();
      card.setPadding(dp(16), dp(16), dp(6), dp(16));
      rounded(card, SURFACE, 22);
      FrameLayout symbol = new FrameLayout(this);
      rounded(symbol, HIGH, 16);
      symbol.addView(
          new Icon(this, "playlist", accent),
          new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
      card.addView(symbol, size(60, 60));
      LinearLayout copy = column();
      copy.setPadding(dp(16), 0, dp(8), 0);
      TextView title = text(playlist.name, 18, TEXT, true);
      title.setSingleLine(true);
      title.setEllipsize(TextUtils.TruncateAt.END);
      copy.addView(title);
      addSpace(copy, 5);
      copy.addView(text(playlist.ids.size() + " músicas", 13, MUTED, false));
      card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
      card.addView(
          iconButton(
              "more",
              "Opções de " + playlist.name,
              MUTED,
              Color.TRANSPARENT,
              48,
              () -> playlistMenu(playlist)));
      clickable(
          card,
          SURFACE,
          22,
          () -> {
            selectedPlaylist = playlist;
            renderPage();
          });
      head.addView(card, size(-1, 96));
      addSpace(head, 12);
    }
    if (library.playlists().isEmpty()) {
      empty(
          head,
          "Suas playlists",
          "Crie uma playlist para reunir suas músicas favoritas.");
      head.addView(button("Criar uma playlist", true, () -> createPlaylist(null)));
    }
    body.addView(scroll(head));
  }

  private void createPlaylist(Track add) {
    EditText field = input("Nome da playlist", "");
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Nova playlist")
            .setView(dialogContent(field))
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Criar", null)
            .create();
    dialog.setOnShowListener(
        w ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      String name = field.getText().toString().trim();
                      if (name.isEmpty()) {
                        field.setError("Dê um nome à playlist");
                        return;
                      }
                      Library.Playlist p = library.createPlaylist(name);
                      if (add != null) library.add(p, add);
                      dialog.dismiss();
                      toast("Playlist criada");
                      if (tab == 2) renderPage();
                    }));
    dialog.show();
  }

  private void pickSongs(Library.Playlist p) {
    List<Track> tracks = library.all();
    if (tracks.isEmpty()) {
      toast("Importe ou salve uma música primeiro");
      return;
    }
    String[] titles = new String[tracks.size()];
    boolean[] selected = new boolean[tracks.size()];
    for (int i = 0; i < tracks.size(); i++) {
      titles[i] = tracks.get(i).title + " — " + tracks.get(i).artist;
      selected[i] = p.ids.contains(tracks.get(i).id);
    }
    new AlertDialog.Builder(this)
        .setTitle("Músicas em " + p.name)
        .setMultiChoiceItems(titles, selected, (d, i, checked) -> selected[i] = checked)
        .setNegativeButton("Cancelar", null)
        .setPositiveButton(
            "Salvar",
            (d, w) -> {
              for (int i = 0; i < tracks.size(); i++)
                if (selected[i]) library.add(p, tracks.get(i));
                else library.remove(p, tracks.get(i).id);
              renderPage();
            })
        .show();
  }

  private void addToPlaylist(Track t) {
    List<Library.Playlist> playlists = library.playlists();
    String[] names = new String[playlists.size() + 1];
    for (int i = 0; i < playlists.size(); i++) names[i] = playlists.get(i).name;
    names[names.length - 1] = "＋ Nova playlist";
    new AlertDialog.Builder(this)
        .setTitle("Adicionar à playlist")
        .setItems(
            names,
            (d, i) -> {
              if (i == playlists.size()) createPlaylist(t);
              else {
                library.add(playlists.get(i), t);
                toast("Adicionada a " + playlists.get(i).name);
              }
            })
        .show();
  }

  private void playlistMenu(Library.Playlist p) {
    new AlertDialog.Builder(this)
        .setTitle(p.name)
        .setItems(
            new String[] {"Renomear", "Excluir playlist"},
            (d, i) -> {
              if (i == 0) {
                EditText field = input("Nome da playlist", p.name);
                new AlertDialog.Builder(this)
                    .setTitle("Renomear playlist")
                    .setView(dialogContent(field))
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton(
                        "Salvar",
                        (a, w) -> {
                          String name = field.getText().toString().trim();
                          if (!name.isEmpty()) {
                            library.rename(p, name);
                            renderPage();
                          }
                        })
                    .show();
              } else
                new AlertDialog.Builder(this)
                    .setTitle("Excluir " + p.name + "?")
                    .setMessage("Seus arquivos de música continuam na biblioteca.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton(
                        "Excluir",
                        (a, w) -> {
                          library.delete(p);
                          selectedPlaylist = null;
                          renderPage();
                        })
                    .show();
            })
        .show();
  }

  private void trackMenu(Track t) {
    List<String> names =
        new ArrayList<>(
            List.of(
                library.liked(t.id) ? "Descurtir" : "Curtir",
                "Adicionar à playlist",
                "Reproduzir a seguir",
                "Letra",
                "Editar informações da música"));
    if (t.offline()) {
      names.add("Recortar áudio");
      names.add("Exportar áudio");
      names.add("Compartilhar áudio");
    } else if (t.downloadable()) names.add("Baixar para ouvir sem internet");
    if (t.page.startsWith("https://")) names.add("Créditos e licença");
    if (!t.offline() && t.id.startsWith("yt_")) names.add("Player do YouTube");
    if (selectedPlaylist != null) names.add("Remover desta playlist");
    if (library.find(t.id) != null) names.add("Remover da biblioteca");
    new AlertDialog.Builder(this)
        .setTitle(t.title)
        .setItems(
            names.toArray(new String[0]),
            (d, i) -> {
              switch (names.get(i)) {
                case "Player do YouTube":
                  if (controller != null) controller.pause();
                  startActivity(new Intent(this, YoutubePlayback.class).putExtra("id", t.id.substring(3)));
                  break;
                case "Créditos e licença":
                  new AlertDialog.Builder(this).setTitle(t.title).setMessage(t.artist + "\n" + t.license)
                      .setPositiveButton("Ver na fonte", (v,w) -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(t.page))))
                      .setNegativeButton("Fechar", null).show();
                  break;
                case "Curtir":
                case "Descurtir":
                  library.toggleLike(t);
                  updatePlayback();
                  if (tab == 0) renderPage();
                  break;
                case "Adicionar à playlist":
                  addToPlaylist(t);
                  break;
                case "Reproduzir a seguir":
                  if (controller != null) {
                    library.put(t);
                    controller.addMediaItem(
                        controller.getMediaItemCount() == 0
                            ? 0
                            : controller.getCurrentMediaItemIndex() + 1,
                        preferred(t).mediaItem());
                    toast("Adicionada à fila");
                  }
                  break;
                case "Letra":
                  showLyrics(t);
                  break;
                case "Editar informações da música":
                  editDetails(t);
                  break;
                case "Baixar para ouvir sem internet":
                  download(t);
                  break;
                case "Recortar áudio":
                  trimDialog(t);
                  break;
                case "Exportar áudio":
                  export(t);
                  break;
                case "Compartilhar áudio":
                  {
                    Uri uri =
                        androidx.core.content.FileProvider.getUriForFile(
                            this,
                            getPackageName() + ".files",
                            new File(Uri.parse(t.uri).getPath()));
                    startActivity(
                        Intent.createChooser(
                            new Intent(Intent.ACTION_SEND)
                                .setType("audio/*")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            "Compartilhar áudio"));
                    break;
                  }
                case "Remover desta playlist":
                  library.remove(selectedPlaylist, t.id);
                  renderPage();
                  break;
                case "Remover da biblioteca":
                  new AlertDialog.Builder(this)
                      .setTitle("Remover esta música?")
                      .setMessage(
                          "A música será removida da biblioteca e das playlists. Exporte uma cópia"
                              + " para guardá-la fora do aplicativo.")
                      .setNegativeButton("Cancelar", null)
                      .setPositiveButton(
                          "Remover",
                          (a, w) -> {
                            library.forget(t.id);
                            if (t.uri.startsWith("file:")) {
                              File file = new File(Uri.parse(t.uri).getPath());
                              if (file.getAbsolutePath()
                                  .startsWith(
                                      new File(getFilesDir(), "music").getAbsolutePath()
                                          + File.separator)) file.delete();
                            }
                            renderPage();
                          })
                      .show();
                  break;
              }
            })
        .show();
  }

  private void editDetails(Track t) {
    LinearLayout content = paddedColumn();
    EditText title = input("Título", t.title),
        artist = input("Artista", t.artist),
        album = input("Álbum", t.album);
    content.addView(title);
    addSpace(content, 12);
    content.addView(artist);
    addSpace(content, 12);
    content.addView(album);
    new AlertDialog.Builder(this)
        .setTitle("Informações da música")
        .setView(content)
        .setNegativeButton("Cancelar", null)
        .setPositiveButton(
            "Salvar",
            (d, w) -> {
              if (!title.getText().toString().trim().isEmpty())
                t.title = title.getText().toString().trim();
              t.artist = artist.getText().toString().trim();
              t.album = album.getText().toString().trim();
              library.put(t);
              renderPage();
            })
        .show();
  }

  private void play(List<Track> queue, int start, boolean shuffle) {
    if (controller == null) {
      toast("Conectando ao reprodutor…");
      return;
    }
    if (queue.isEmpty()) {
      toast("Adicione uma música primeiro");
      return;
    }
    int selectedIndex = Math.max(0, Math.min(start, queue.size() - 1));
    Track selected = preferred(queue.get(selectedIndex));
    // YouTube tracks use the official embedded player; downloaded files stay native.
    if (!selected.offline() && Online.validSource(selected.source)) {
      String id = selected.id.startsWith("yt_") ? selected.id.substring(3) : "";
      if (!id.matches("[A-Za-z0-9_-]{11}")) {
        toast("Link do YouTube inválido.");
        return;
      }
      controller.pause();
      startActivity(new Intent(this, YoutubePlayback.class).putExtra("id", id));
      return;
    }
    List<MediaItem> items = new ArrayList<>();
    List<Track> nativeQueue = new ArrayList<>();
    int nativeStart = 0;
    for (int i = 0; i < queue.size(); i++) {
      Track t = preferred(queue.get(i));
      if (!t.offline() && Online.validSource(t.source)) continue;
      if (i == selectedIndex) nativeStart = items.size();
      nativeQueue.add(t);
      items.add(t.mediaItem());
    }
    if (items.isEmpty()) return;
    library.rememberQueue(nativeQueue);
    controller.setShuffleModeEnabled(shuffle);
    controller.setMediaItems(items, nativeStart, 0);
    controller.prepare();
    controller.play();
    updatePlayback();
  }

  private Track preferred(Track track) {
    Track stored = library.find(track.id);
    return stored != null && stored.offline() ? stored : track;
  }

  private Track current() {
    if (controller == null || controller.getCurrentMediaItem() == null) return null;
    return library.find(controller.getCurrentMediaItem().mediaId);
  }

  private void togglePlayback() {
    if (controller == null || controller.getMediaItemCount() == 0) return;
    if (controller.getPlayWhenReady()) controller.pause();
    else {
      if (controller.getPlaybackState() == Player.STATE_IDLE
          || controller.getPlaybackState() == Player.STATE_ENDED) controller.prepare();
      controller.play();
    }
    updatePlayback();
  }

  private static String time(long millis) {
    long seconds = Math.max(0, millis) / 1000;
    return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
  }

  private void updatePlayback() {
    if (controller == null) return;
    Track track = current();
    mini.setVisibility(track == null ? View.GONE : View.VISIBLE);
    if (track == null) return;
    miniTitle.setText(track.title);
    miniArtist.setText(
        controller.getPlaybackState() == Player.STATE_BUFFERING ? "Carregando áudio…" : track.artist);
    miniPlay.kind(controller.getPlayWhenReady() ? "pause" : "play");
    if (!track.id.equals(miniArt.getContentDescription())) {
      Artwork.load(miniArt, track);
      miniArt.setContentDescription(track.id);
    }
    if (playerDialog != null && playerDialog.isShowing()) {
      if (!track.id.equals(renderedTrack)) {
        renderedTrack = track.id;
        playerTitle.setText(track.title);
        playerArtist.setText(track.artist);
        Artwork.load(playerArt, track, true);
      }
      playerPlay.kind(controller.getPlayWhenReady() ? "pause" : "play");
      Integer progress = DownloadService.progress.get(track.id);
      boolean eligible = track.downloadable();
      saveButton.setVisibility(eligible ? View.VISIBLE : View.GONE);
      saveButton.setEnabled(progress == null && !track.offline());
      ((Icon)saveButton.getChildAt(0)).kind(track.offline() ? "check" : "download");
      saveButton.setContentDescription(track.offline() ? "Disponível sem internet" : "Baixar música");
      saveProgress.setVisibility(progress == null ? View.GONE : View.VISIBLE);
      if (progress != null) {
        saveProgress.setIndeterminate(progress < 0);
        if (progress >= 0) saveProgress.setProgress(progress);
        saveProgress.setContentDescription(progress < 0 ? "Preparando download" : "Download " + progress + "%");
      }
      playerLike.kind(library.liked(track.id) ? "heartfill" : "heart");
      playerShuffle.color(controller.getShuffleModeEnabled() ? accent : MUTED);
      playerRepeat.color(controller.getRepeatMode() != Player.REPEAT_MODE_OFF ? accent : MUTED);
      repeatLabel.setText(controller.getRepeatMode() == Player.REPEAT_MODE_ONE ? "1" : "");
      long duration = controller.getDuration();
      if (duration == C.TIME_UNSET || duration <= 0) duration = track.duration;
      long position = controller.getCurrentPosition();
      playerSeek.setMax((int) (Math.max(0, duration) / 1000));
      if (!seeking) playerSeek.setProgress((int) (position / 1000));
      playerPosition.setText(time(position));
      playerDuration.setText(time(duration));
    }
    if (lyricsDialog != null
        && lyricsDialog.isShowing()
        && lrcTrack != null
        && lrcTrack.id.equals(track.id)) {
      int active = Lyrics.active(lyricLines, controller.getCurrentPosition());
      if (active != lastLyric) {
        lastLyric = active;
        for (int i = 0; i < lyricViews.size(); i++)
          lyricViews.get(i).setTextColor(i == active ? accent : MUTED);
        if (active >= 0 && active < lyricViews.size())
          lyricsScroll.smoothScrollTo(0, Math.max(0, lyricViews.get(active).getTop() - dp(140)));
      }
    }
  }

  private void showPlayer() {
    if (current() == null) return;
    if (playerDialog != null) playerDialog.dismiss();
    playerDialog = new Dialog(this);
    LinearLayout content = paddedColumn();
    content.setBackgroundColor(BG);
    LinearLayout top = row();
    top.addView(iconButton("down", "Fechar reprodutor", TEXT, HIGH, 48, () -> playerDialog.dismiss()));
    TextView label = text("TOCANDO AGORA", 12, MUTED, true);
    label.setLetterSpacing(.15f);
    label.setGravity(Gravity.CENTER);
    label.setContentDescription("Abrir fila de reprodução");
    label.setOnClickListener(v -> showQueue());
    top.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
    top.addView(
        iconButton(
            "more",
            "Opções da música",
            TEXT,
            Color.TRANSPARENT,
            48,
            () -> {
              Track t = current();
              if (t != null) trackMenu(t);
            }));
    content.addView(top);
    addSpace(content, 22);
    playerArt = new ImageView(this);
    outline(playerArt, 30);
    int width =
        Math.min(
            400,
            (int)
                    (getResources().getDisplayMetrics().widthPixels
                        / getResources().getDisplayMetrics().density)
                - 44);
    int screenHeightDp =
        (int)
            (getResources().getDisplayMetrics().heightPixels
                / getResources().getDisplayMetrics().density);
    int artworkHeight = Math.max(120, Math.min(width, screenHeightDp - 420));
    content.addView(playerArt, size(-1, artworkHeight));
    addSpace(content, 24);
    LinearLayout info = row();
    LinearLayout copy = column();
    playerTitle = text("", 25, TEXT, true);
    playerTitle.setMaxLines(2);
    playerTitle.setEllipsize(TextUtils.TruncateAt.END);
    playerArtist = text("", 15, MUTED, false);
    copy.addView(playerTitle);
    addSpace(copy, 6);
    copy.addView(playerArtist);
    info.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
    FrameLayout like =
        iconButton(
            "heart",
            "Curtir esta música",
            accent,
            HIGH,
            48,
            () -> {
              Track t = current();
              if (t != null) {
                library.toggleLike(t);
                updatePlayback();
              }
            });
    playerLike = (Icon) like.getChildAt(0);
    saveButton = iconButton("download", "Baixar música", TEXT, HIGH, 48, () -> {
      Track selected = current();
      if (selected != null && !selected.offline() && !DownloadService.progress.containsKey(selected.id))
        download(selected);
    });
    info.addView(saveButton);
    LinearLayout.LayoutParams heartSpace = size(48, 48);
    heartSpace.leftMargin = dp(6);
    info.addView(like, heartSpace);
    content.addView(info);
    saveProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    saveProgress.setProgressTintList(ColorStateList.valueOf(DOWNLOAD_BLUE));
    saveProgress.setIndeterminateTintList(ColorStateList.valueOf(DOWNLOAD_BLUE));
    saveProgress.setVisibility(View.GONE);
    content.addView(saveProgress, size(-1, 8));
    addSpace(content, 18);
    playerSeek = new SeekBar(this);
    playerSeek.setProgressTintList(ColorStateList.valueOf(accent));
    playerSeek.setThumbTintList(ColorStateList.valueOf(accent));
    playerSeek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onStartTrackingTouch(SeekBar v) {
            seeking = true;
          }

          @Override
          public void onStopTrackingTouch(SeekBar v) {
            if (controller != null) controller.seekTo(v.getProgress() * 1000L);
            seeking = false;
          }

          @Override
          public void onProgressChanged(SeekBar v, int progress, boolean user) {
            if (user) playerPosition.setText(time(progress * 1000L));
          }
        });
    content.addView(playerSeek, size(-1, 36));
    LinearLayout times = row();
    playerPosition = text("0:00", 12, MUTED, false);
    playerDuration = text("0:00", 12, MUTED, false);
    playerDuration.setGravity(Gravity.END);
    times.addView(playerPosition, new LinearLayout.LayoutParams(0, -2, 1));
    times.addView(playerDuration);
    content.addView(times);
    addSpace(content, 22);
    LinearLayout controls = row();
    controls.setGravity(Gravity.CENTER);
    FrameLayout shuffle =
        iconButton(
            "shuffle",
            "Alternar ordem aleatória",
            MUTED,
            Color.TRANSPARENT,
            48,
            () -> {
              controller.setShuffleModeEnabled(!controller.getShuffleModeEnabled());
              updatePlayback();
            });
    playerShuffle = (Icon) shuffle.getChildAt(0);
    controls.addView(shuffle);
    controls.addView(
        iconButton(
            "prev",
            "Música anterior",
            TEXT,
            Color.TRANSPARENT,
            52,
            () -> controller.seekToPrevious()));
    FrameLayout play =
        iconButton("play", "Reproduzir ou pausar", TEXT, HIGH, 80, this::togglePlayback);
    playerPlay = (Icon) play.getChildAt(0);
    playerPlay.setLayoutParams(new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
    LinearLayout.LayoutParams pp = size(80, 80);
    pp.setMargins(dp(12), 0, dp(12), 0);
    controls.addView(play, pp);
    controls.addView(
        iconButton(
            "next",
            "Próxima música",
            TEXT,
            Color.TRANSPARENT,
            52,
            () -> controller.seekToNextMediaItem()));
    FrameLayout repeat =
        iconButton(
            "repeat",
            "Alterar modo de repetição",
            MUTED,
            Color.TRANSPARENT,
            48,
            () -> {
              controller.setRepeatMode((controller.getRepeatMode() + 1) % 3);
              updatePlayback();
            });
    playerRepeat = (Icon) repeat.getChildAt(0);
    repeatLabel = text("", 9, accent, true);
    FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER);
    repeat.addView(repeatLabel, rp);
    controls.addView(repeat);
    content.addView(controls);
    addSpace(content, 22);
    LinearLayout tools = row();
    tools.addView(
        button(
            "Letra",
            false,
            () -> {
              Track t = current();
              if (t != null) showLyrics(t);
            }),
        new LinearLayout.LayoutParams(0, dp(48), 1));
    LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(0, dp(48), 1);
    ep.leftMargin = dp(12);
    tools.addView(button("Efeitos sonoros", false, this::effectsDialog), ep);
    content.addView(tools);
    playerDialog.setContentView(scroll(content));
    playerDialog.show();
    playerDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
    playerDialog.getWindow().setLayout(-1, -1);
    renderedTrack = "";
    updatePlayback();
  }

  private LinearLayout dialogContent(View view) {
    LinearLayout content = paddedColumn();
    content.addView(view);
    return content;
  }

  private void showQueue() {
    if (controller == null || controller.getMediaItemCount() == 0) return;
    String[] titles = new String[controller.getMediaItemCount()];
    for (int i = 0; i < titles.length; i++)
      titles[i] =
          (i == controller.getCurrentMediaItemIndex() ? "▶  " : "")
              + controller.getMediaItemAt(i).mediaMetadata.title;
    new AlertDialog.Builder(this)
        .setTitle("Fila de reprodução")
        .setItems(
            titles,
            (d, i) -> {
              controller.seekToDefaultPosition(i);
              controller.prepare();
              controller.play();
            })
        .setNegativeButton("Fechar", null)
        .setNeutralButton(
            "Remover uma música",
            (d, w) -> {
              new AlertDialog.Builder(this)
                  .setTitle("Remover da fila")
                  .setItems(
                      titles,
                      (a, i) -> {
                        controller.removeMediaItem(i);
                        updatePlayback();
                      })
                  .setNegativeButton("Cancelar", null)
                  .show();
            })
        .show();
  }

  private void importMenu() {
    new AlertDialog.Builder(this)
        .setTitle("Adicionar músicas")
        .setItems(
            new String[] {"Escolher arquivos de áudio", "Importar uma pasta"},
            (d, i) -> {
              if (i == 0) chooseAudio();
              else
                startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    11);
            })
        .show();
  }

  private void chooseAudio() {
    Intent intent =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("audio/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    startActivityForResult(intent, 10);
  }

  private void importUris(List<Uri> uris) {
    toast("Importando " + uris.size() + " música" + (uris.size() == 1 ? "" : "s") + "…");
    RiffApplication.IO.execute(
        () -> {
          int count = 0;
          String failure = "";
          for (Uri uri : uris) {
            try {
              Importer.importAudio(this, uri);
              count++;
            } catch (Exception e) {
              failure = DownloadService.friendly(e);
            }
          }
          int done = count;
          String message = failure;
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                tab = 0;
                renderPage();
                toast("Total importado: " + done + " música" + (done == 1 ? "" : "s"));
                if (!message.isEmpty()) error("Algumas músicas não foram importadas", message);
              });
        });
  }

  private void importFolder(Uri tree) {
    toast("Procurando arquivos de áudio…");
    RiffApplication.IO.execute(
        () -> {
          try {
            List<Uri> files = new ArrayList<>();
            collectAudio(tree, DocumentsContract.getTreeDocumentId(tree), files, 0);
            runOnUiThread(
                () -> {
                  if (files.isEmpty()) toast("Nenhum arquivo de áudio encontrado");
                  else importUris(files);
                });
          } catch (Exception e) {
            runOnUiThread(() -> error("Não foi possível ler a pasta", DownloadService.friendly(e)));
          }
        });
  }

  private void collectAudio(Uri tree, String id, List<Uri> files, int depth) throws Exception {
    if (depth > 12 || files.size() > 5000) return;
    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
    try (android.database.Cursor cursor =
        getContentResolver()
            .query(
                children,
                new String[] {
                  DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                  DocumentsContract.Document.COLUMN_MIME_TYPE,
                  DocumentsContract.Document.COLUMN_DISPLAY_NAME
                },
                null,
                null,
                null)) {
      if (cursor == null) return;
      while (cursor.moveToNext()) {
        String child = cursor.getString(0), mime = cursor.getString(1), name = cursor.getString(2);
        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime))
          collectAudio(tree, child, files, depth + 1);
        else if ((mime != null && mime.startsWith("audio/"))
            || (name != null
                && name.toLowerCase(Locale.ROOT)
                    .matches(".*\\.(mp3|m4a|aac|flac|wav|ogg|opus|webm)$")))
          files.add(DocumentsContract.buildDocumentUriUsingTree(tree, child));
      }
    }
  }

  private void notifications() {
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 20);
  }

  private void download(Track t) { chooseDownload(List.of(t)); }

  private void chooseDownload(List<Track> tracks) {
    String[] formats = {"mp3", "m4a", "flac", "opus", "wav"};
    new AlertDialog.Builder(this)
        .setTitle("Formato do download")
        .setItems(
            new String[] {"MP3", "M4A (AAC)", "FLAC", "Opus", "WAV"},
            (d, i) -> {
              String format = formats[i];
              if (format.equals("flac") || format.equals("wav")) queueDownload(tracks, format, "0");
              else
                new AlertDialog.Builder(this)
                    .setTitle("Qualidade do áudio")
                    .setItems(
                        new String[] {"Melhor disponível", "128 kbps", "192 kbps", "320 kbps"},
                        (a, j) ->
                            queueDownload(tracks, format, new String[] {"0", "128K", "192K", "320K"}[j]))
                    .show();
            })
        .show();
  }

  private void queueDownload(List<Track> tracks, String format, String quality) {
    notifications();
    int count = 0;
    for (Track t : tracks) {
      if (preferred(t).offline() || DownloadService.progress.containsKey(t.id)) continue;
      count++;
      startForegroundService(
        new Intent(this, DownloadService.class)
            .putExtra("track", t.json().toString())
            .putExtra("format", format)
            .putExtra("quality", quality));
    }
    toast(count == 0 ? "As músicas já estão salvas ou na fila." : count + " na fila de download.");
    if (tab == 2) renderPage();
  }

  private void exportPlaylist(List<Track> tracks, Uri tree) {
    RiffApplication.IO.execute(() -> {
      int saved = 0, failed = 0;
      Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
      for (Track track : tracks) {
        if (!track.offline()) continue;
        Uri created = null;
        try {
          Uri source = Uri.parse(track.uri);
          String name = source.getLastPathSegment();
          String ext = name == null || name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.') + 1);
          if (!ext.matches("[A-Za-z0-9]{1,8}")) ext = "";
          String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
          String display = (track.artist + " - " + track.title).replaceAll("[/:*?<>|]", "_");
          created = DocumentsContract.createDocument(getContentResolver(), parent, mime == null ? "audio/*" : mime,
              display + (ext.isEmpty() ? "" : "." + ext));
          if (created == null) throw new java.io.IOException("Falha ao criar arquivo");
          try (InputStream in = getContentResolver().openInputStream(source);
               OutputStream out = getContentResolver().openOutputStream(created)) {
            if (in == null || out == null) throw new java.io.IOException("Falha ao abrir arquivo");
            Io.copy(in, out);
          }
          saved++;
        } catch (Exception e) {
          failed++;
          if (created != null) try { DocumentsContract.deleteDocument(getContentResolver(), created); } catch (Exception ignored) {}
        }
      }
      String message = "Arquivos salvos: " + saved + (failed > 0 ? ". Falhas: " + failed : "");
      runOnUiThread(() -> toast(message));
    });
  }

  private void export(Track t) {
    exportTrack = t;
    String ext = t.uri.substring(t.uri.lastIndexOf('.'));
    if (!ext.matches("\\.[a-zA-Z0-9]{1,8}")) ext = ".mp3";
    startActivityForResult(
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
            .putExtra(Intent.EXTRA_TITLE, t.title.replaceAll("[/:*?<>|]", "_") + ext),
        12);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (result != RESULT_OK || data == null) return;
    if (request == 14 && data.getData() != null && exportPlaylistId != null) {
      for (Library.Playlist playlist : library.playlists()) {
        if (exportPlaylistId.equals(playlist.id)) {
          exportPlaylist(library.contents(playlist), data.getData());
          break;
        }
      }
      exportPlaylistId = null;
    } else if (request == 10) {
      List<Uri> files = new ArrayList<>();
      if (data.getClipData() != null)
        for (int i = 0; i < data.getClipData().getItemCount(); i++)
          files.add(data.getClipData().getItemAt(i).getUri());
      else if (data.getData() != null) files.add(data.getData());
      importUris(files);
    } else if (request == 11 && data.getData() != null) importFolder(data.getData());
    else if (request == 12 && data.getData() != null && exportTrack != null) {
      Track t = exportTrack;
      Uri uri = data.getData();
      RiffApplication.IO.execute(
          () -> {
            try (InputStream in = getContentResolver().openInputStream(Uri.parse(t.uri));
                OutputStream out = getContentResolver().openOutputStream(uri)) {
              if (in == null || out == null)
                throw new IllegalStateException("Não foi possível abrir o arquivo");
              Io.copy(in, out);
              runOnUiThread(() -> toast("Áudio exportado"));
            } catch (Exception e) {
              runOnUiThread(() -> error("Falha ao exportar", DownloadService.friendly(e)));
            }
          });
    } else if (request == 13 && data.getData() != null && lrcTrack != null) {
      Track t = lrcTrack;
      Uri uri = data.getData();
      RiffApplication.IO.execute(
          () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
              if (in == null) throw new IllegalStateException("Não foi possível ler a letra");
              String lrc = new String(Io.read(in), StandardCharsets.UTF_8);
              Lyrics.save(this, t, lrc);
              runOnUiThread(() -> showLyrics(t));
            } catch (Exception e) {
              runOnUiThread(() -> error("Falha ao importar a letra", DownloadService.friendly(e)));
            }
          });
    }
  }

  private void trimDialog(Track t) {
    LinearLayout content = paddedColumn();
    content.addView(
        text(
            "Salve o trecho como um novo MP3. O original continua na biblioteca.",
            14,
            MUTED,
            false));
    addSpace(content, 18);
    EditText start = input("Início em segundos", "0"),
        end = input("Fim em segundos", String.format(Locale.US, "%.1f", t.duration / 1000.0));
    start.setInputType(8194);
    end.setInputType(8194);
    content.addView(text("Início (segundos)", 12, MUTED, false));
    content.addView(start);
    addSpace(content, 12);
    content.addView(text("Fim (segundos)", 12, MUTED, false));
    content.addView(end);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Recortar áudio")
            .setView(content)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar trecho", null)
            .create();
    dialog.setOnShowListener(
        v ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    w -> {
                      double from, to;
                      try {
                        from = Double.parseDouble(start.getText().toString());
                        to = Double.parseDouble(end.getText().toString());
                        if (!Double.isFinite(from)
                            || !Double.isFinite(to)
                            || from < 0
                            || to <= from
                            || (t.duration > 0 && to > t.duration / 1000.0 + .5))
                          throw new IllegalArgumentException();
                      } catch (Exception e) {
                        end.setError("Escolha um início e um fim válidos");
                        return;
                      }
                      dialog.dismiss();
                      toast("Salvando trecho…");
                      RiffApplication.IO.execute(
                          () -> {
                            try {
                              Track edited = Editor.trim(this, t, from, to);
                              runOnUiThread(
                                  () -> {
                                    toast("Salvo: " + edited.title);
                                    if (tab == 0) renderPage();
                                  });
                            } catch (Exception e) {
                              runOnUiThread(
                                  () -> error("Falha ao recortar áudio", DownloadService.friendly(e)));
                            }
                          });
                    }));
    dialog.show();
  }

  private void showLyrics(Track t) {
    lrcTrack = t;
    if (lyricsDialog != null) lyricsDialog.dismiss();
    lyricsDialog = new Dialog(this);
    LinearLayout content = paddedColumn();
    content.setBackgroundColor(BG);
    LinearLayout top = row();
    top.addView(heading("Letra", t.title), new LinearLayout.LayoutParams(0, -2, 1));
    top.addView(iconButton("close", "Fechar letra", TEXT, HIGH, 48, () -> lyricsDialog.dismiss()));
    content.addView(top);
    addSpace(content, 18);
    LinearLayout actions = row();
    actions.addView(
        button(
            "Importar LRC",
            false,
            () ->
                startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE),
                    13)),
        new LinearLayout.LayoutParams(0, dp(48), 1));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
    p.leftMargin = dp(10);
    actions.addView(button("Editar letra", false, () -> editLyrics(t)), p);
    content.addView(actions);
    addSpace(content, 10);
    content.addView(button("Sincronizar a letra com a música", false, () -> syncLyrics(t)));
    if (settings.getBoolean("onlineLyrics", true)) {
      addSpace(content, 6);
      content.addView(button("Consultar outra fonte · Lyrics.ovh", false, () -> alternateLyrics(t)));
    }
    addSpace(content, 20);
    lyricsScroll = new ScrollView(this);
    LinearLayout lines = column();
    TextView loading = text("Procurando letra…", 16, MUTED, false);
    lines.addView(loading);
    lyricsScroll.addView(lines);
    content.addView(lyricsScroll, new LinearLayout.LayoutParams(-1, 0, 1));
    lyricLines = new ArrayList<>();
    lyricViews = new ArrayList<>();
    lastLyric = -1;
    lyricsDialog.setContentView(content);
    lyricsDialog.show();
    lyricsDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
    lyricsDialog.getWindow().setLayout(-1, -1);
    Dialog target = lyricsDialog;
    RiffApplication.IO.execute(
        () -> {
          try {
            String value = Lyrics.get(this, t, settings.getBoolean("onlineLyrics", true));
            List<Lyrics.Line> parsed = Lyrics.parse(value);
            runOnUiThread(
                () -> {
                  if (!target.isShowing() || target != lyricsDialog) return;
                  lines.removeAllViews();
                  lyricLines = parsed;
                  lyricViews = new ArrayList<>();
                  if (value.isBlank()) {
                    lines.addView(
                        text(
                            "Letra não encontrada. Importe um arquivo LRC ou escreva a letra.",
                            17,
                            MUTED,
                            false));
                    return;
                  }
                  for (Lyrics.Line line : parsed) {
                    TextView label = text(line.text.isEmpty() ? "♪" : line.text, 22, MUTED, true);
                    label.setPadding(0, dp(12), 0, dp(12));
                    if (line.time >= 0)
                      label.setOnClickListener(
                          w -> {
                            Track playing = current();
                            if (playing != null && playing.id.equals(t.id))
                              controller.seekTo(line.time);
                          });
                    lines.addView(label);
                    lyricViews.add(label);
                  }
                  updatePlayback();
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> {
                  if (target.isShowing()) {
                    lines.removeAllViews();
                    lines.addView(
                        text(
                            "Letra indisponível. Você ainda pode importar ou editar a letra.\n\n"
                                + DownloadService.friendly(e),
                            15,
                            MUTED,
                            false));
                  }
                });
          }
        });
  }

  private void alternateLyrics(Track t) {
    Dialog original = lyricsDialog;
    toast("Consultando Lyrics.ovh…");
    RiffApplication.IO.execute(() -> {
      try {
        String found = Lyrics.alternative(t);
        runOnUiThread(() -> {
          if (isDestroyed() || !original.isShowing()) return;
          if (found.isBlank()) { toast("Lyrics.ovh não encontrou esta letra."); return; }
          new AlertDialog.Builder(this).setTitle("Letra de " + t.title)
              .setMessage(found).setNegativeButton("Cancelar", null)
              .setPositiveButton("Usar esta letra", (dialog, which) -> {
                try { Lyrics.save(this, t, found); showLyrics(t); }
                catch (Exception e) { error("Falha ao salvar a letra", DownloadService.friendly(e)); }
              }).show();
        });
      } catch (Exception e) {
        runOnUiThread(() -> { if (original.isShowing()) error("Lyrics.ovh indisponível", DownloadService.friendly(e)); });
      }
    });
  }

  private void editLyrics(Track t) {
    EditText field = input("Texto simples ou letra sincronizada com [00:00.00]", "");
    field.setSingleLine(false);
    field.setMinLines(8);
    field.setGravity(Gravity.TOP);
    field.setInputType(131073);
    RiffApplication.IO.execute(
        () -> {
          try {
            String cached = Lyrics.get(this, t, false);
            runOnUiThread(() -> field.setText(cached));
          } catch (Exception ignored) {
          }
        });
    new AlertDialog.Builder(this)
        .setTitle("Sua letra")
        .setView(dialogContent(field))
        .setNegativeButton("Cancelar", null)
        .setPositiveButton(
            "Salvar",
            (d, w) -> {
              try {
                Lyrics.save(this, t, field.getText().toString());
                showLyrics(t);
              } catch (Exception e) {
                error("Falha ao salvar a letra", DownloadService.friendly(e));
              }
            })
        .show();
  }

  private void syncLyrics(Track track) {
    if (current() == null || !current().id.equals(track.id)) {
      toast("Reproduza a música antes de sincronizar a letra");
      return;
    }
    List<Lyrics.Line> lines = new ArrayList<>(lyricLines);
    if (lines.isEmpty()) {
      toast("Adicione ou importe a letra primeiro");
      return;
    }
    Dialog sync = new Dialog(this);
    LinearLayout content = paddedColumn();
    content.addView(text("Sincronizar letra", 24, TEXT, true));
    addSpace(content, 10);
    content.addView(
        text(
            "Reproduza a música e toque em cada verso quando ouvi-lo. Toque novamente para ajustar o tempo.",
            14,
            MUTED,
            false));
    addSpace(content, 14);
    content.addView(button("Reproduzir / pausar", false, this::togglePlayback));
    addSpace(content, 14);
    long[] times = new long[lines.size()];
    for (int i = 0; i < lines.size(); i++) {
      int index = i;
      Lyrics.Line line = lines.get(i);
      times[i] = line.time;
      TextView label =
          text((line.time < 0 ? "—:—" : time(line.time)) + "  " + line.text, 16, TEXT, false);
      label.setPadding(dp(10), dp(15), dp(10), dp(15));
      clickable(
          label,
          HIGH,
          12,
          () -> {
            Track playing = current();
            if (playing == null || !playing.id.equals(track.id)) {
              toast("Volte para a música que está sincronizando");
              return;
            }
            times[index] = controller.getCurrentPosition();
            label.setText(time(times[index]) + "  " + line.text);
            label.setTextColor(accent);
          });
      content.addView(label);
      addSpace(content, 5);
    }
    addSpace(content, 16);
    content.addView(
        button(
            "Salvar sincronização",
            true,
            () -> {
              StringBuilder lrc = new StringBuilder();
              for (int i = 0; i < lines.size(); i++) {
                if (times[i] < 0) {
                  toast("Toque em cada verso antes de salvar");
                  return;
                }
                long value = times[i];
                lrc.append(
                    String.format(
                        Locale.US,
                        "[%02d:%02d.%03d]%s\n",
                        value / 60000,
                        (value / 1000) % 60,
                        value % 1000,
                        lines.get(i).text));
              }
              try {
                Lyrics.save(this, track, lrc.toString());
                sync.dismiss();
                showLyrics(track);
              } catch (Exception e) {
                error("Falha ao salvar a sincronização", DownloadService.friendly(e));
              }
            }));
    addSpace(content, 10);
    content.addView(button("Cancelar", false, sync::dismiss));
    sync.setContentView(scroll(content));
    sync.show();
    sync.getWindow().setBackgroundDrawable(shape(SURFACE, 24));
    sync.getWindow().setLayout(-1, (int) (getResources().getDisplayMetrics().heightPixels * .85));
  }

  private void effectsDialog() {
    LinearLayout content = paddedColumn();
    content.addView(text("Ajustar o som", 22, TEXT, true));
    addSpace(content, 8);
    content.addView(
        text(
            "Os efeitos são aplicados durante a reprodução. A disponibilidade depende do aparelho.",
            13,
            MUTED,
            false));
    addSpace(content, 20);
    slider(content, "Velocidade", "speed", .5f, 2f, settings.getFloat("speed", 1f), 100, false);
    slider(content, "Tom", "pitch", .5f, 2f, settings.getFloat("pitch", 1f), 100, false);
    Switch equalizer = new Switch(this);
    equalizer.setText("Equalizador");
    equalizer.setTextColor(TEXT);
    equalizer.setChecked(settings.getBoolean("eq", false));
    equalizer.setOnCheckedChangeListener(
        (v, checked) -> {
          settings.edit().putBoolean("eq", checked).apply();
          effects();
        });
    content.addView(equalizer, size(-1, 50));
    String[] bands = {"60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz"};
    for (int i = 0; i < 5; i++)
      slider(
          content, bands[i], "band" + i, -1500, 1500, settings.getInt("band" + i, 0), 3000, true);
    slider(content, "Reforço de graves", "bass", 0, 1000, settings.getInt("bass", 0), 1000, true);
    slider(content, "Eco", "echo", 0, 1000, settings.getInt("echo", 0), 1000, true);
    slider(
        content, "Distorção", "distortion", 0, 1000, settings.getInt("distortion", 0), 1000, true);
    TextView reverb = text("Reverberação", 15, TEXT, true);
    content.addView(reverb);
    addSpace(content, 10);
    chips(
        content,
        new String[] {"Desativado", "Sala", "Salão"},
        settings.getInt("reverb", 0) == 0 ? 0 : settings.getInt("reverb", 0) == 1 ? 1 : 2,
        i -> {
          settings.edit().putInt("reverb", i == 0 ? 0 : i == 1 ? 1 : 5).apply();
          effects();
        });
    addSpace(content, 20);
    Dialog dialog = new Dialog(this);
    content.addView(
        button(
            "Redefinir efeitos",
            false,
            () -> {
              SharedPreferences.Editor edit =
                  settings
                      .edit()
                      .putFloat("speed", 1f)
                      .putFloat("pitch", 1f)
                      .putBoolean("eq", false)
                      .putInt("bass", 0)
                      .putInt("echo", 0)
                      .putInt("distortion", 0)
                      .putInt("reverb", 0);
              for (int i = 0; i < 10; i++) edit.putInt("band" + i, 0);
              edit.apply();
              effects();
              dialog.dismiss();
              effectsDialog();
            }));
    addSpace(content, 10);
    content.addView(button("Concluir", true, dialog::dismiss));
    dialog.setContentView(scroll(content));
    dialog.show();
    dialog.getWindow().setBackgroundDrawable(shape(SURFACE, 26));
    dialog.getWindow().setLayout(-1, (int) (getResources().getDisplayMetrics().heightPixels * .86));
  }

  private void slider(
      LinearLayout content,
      String title,
      String key,
      float min,
      float max,
      float initial,
      int steps,
      boolean integer) {
    TextView label = text(title + "  ·  " + effectValue(key, initial), 14, TEXT, false);
    content.addView(label);
    SeekBar seek = new SeekBar(this);
    seek.setMax(steps);
    seek.setProgress(Math.round((initial - min) / (max - min) * steps));
    seek.setProgressTintList(ColorStateList.valueOf(accent));
    seek.setThumbTintList(ColorStateList.valueOf(accent));
    seek.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          @Override
          public void onStartTrackingTouch(SeekBar v) {}

          @Override
          public void onStopTrackingTouch(SeekBar v) {
            effects();
          }

          @Override
          public void onProgressChanged(SeekBar v, int progress, boolean user) {
            if (!user) return;
            float value = min + (max - min) * progress / steps;
            label.setText(title + "  ·  " + effectValue(key, value));
            if (integer) settings.edit().putInt(key, Math.round(value)).apply();
            else settings.edit().putFloat(key, value).apply();
          }
        });
    content.addView(seek, size(-1, 42));
    addSpace(content, 8);
  }

  private String effectValue(String key, float value) {
    if (key.startsWith("band")) return String.format(Locale.US, "%+.1f dB", value / 100);
    if (key.equals("bass") || key.equals("echo") || key.equals("distortion"))
      return Math.round(value / 10) + "%";
    return String.format(Locale.US, "%.2f×", value);
  }

  private void effects() {
    if (controller != null)
      controller.sendCustomCommand(
          new SessionCommand(PlaybackService.EFFECTS, Bundle.EMPTY), Bundle.EMPTY);
  }

  AlertDialog downloadEngines() {
    Track active = current();
    boolean useTrack = active != null && Online.validSource(active.source);
    String url = useTrack ? active.source : "https://www.youtube.com/watch?v=jNQXAC9IVRw";
    String title = useTrack ? active.title : "Me at the zoo (vídeo curto de teste)";
    String[] engines = Online.ENGINES;
    LinearLayout panel = paddedColumn();
    panel.addView(text("Escolha a fonte para baixar e testar. O modo Automático tenta yt-dlp e, se falhar, NewPipe.", 14, TEXT, false));
    panel.addView(text("yt-dlp incluído: " + BuildConfig.BUNDLED_ENGINE, 13, MUTED, false));
    android.widget.RadioGroup group = new android.widget.RadioGroup(this);
    panel.addView(group);
    TextView[] statuses = new TextView[engines.length];
    for (int i = 0; i < engines.length; i++) {
      String engine = engines[i];
      android.widget.RadioButton choice = new android.widget.RadioButton(this);
      choice.setId(View.generateViewId());
      choice.setTag(engine);
      choice.setText(engine);
      choice.setTextColor(TEXT);
      group.addView(choice);
      if (engine.equals(settings.getString("downloadEngine", "yt-dlp"))) group.check(choice.getId());

    }
    addSpace(panel, 10);
    panel.addView(text("O teste baixa uma cópia temporária de “" + title + "” em MP3 e a apaga ao terminar.", 13, MUTED, false));
    for (int i = 0; i < engines.length; i++) {
      String engine = engines[i];
      statuses[i] = text(engine + " · " + settings.getString("lastTest." + engine, "Ainda sem teste"), 13, TEXT, false);
      addSpace(panel, 8);
      panel.addView(statuses[i]);
    }
    AlertDialog dialog = new AlertDialog.Builder(this)
        .setTitle("Mecanismo de download").setView(scroll(panel))
        .setPositiveButton("Fechar", null).setNeutralButton("Testar fontes", null)
        .setNegativeButton("Atualizar yt-dlp", null).create();
    dialog.show();
    android.widget.Button test = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
    android.widget.Button update = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
    group.setOnCheckedChangeListener((g, id) -> {
      String engine = (String) g.findViewById(id).getTag();
      settings.edit().putString("downloadEngine", engine).apply();
      test.setText("Testar " + engine);
    });
    test.setText("Testar " + settings.getString("downloadEngine", "yt-dlp"));
    String process = "engine-test-" + java.util.UUID.randomUUID();
    java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
    java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<?>> task = new java.util.concurrent.atomic.AtomicReference<>();
    dialog.setOnDismissListener(v -> {
      closed.set(true);
      java.util.concurrent.Future<?> running = task.get();
      if (running != null && !running.isDone()) {
        running.cancel(true);
        YoutubeDL.getInstance().destroyProcessById(process);
      }
      if (!isDestroyed() && !isFinishing() && tab == 3) renderPage();
    });
    update.setOnClickListener(v -> {
      test.setEnabled(false);
      update.setEnabled(false);
      update.setText("Atualizando…");
      RiffApplication.IO.execute(() -> {
        String message;
        try {
          Online.init(this);
          YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel._STABLE);
          settings.edit().remove("lastTest.yt-dlp").remove("lastTest.NewPipe").remove("lastTest." + Online.AUTO).apply();
          message = "yt-dlp atualizado. Toque em Testar fontes para conferir.";
        } catch (Exception e) { message = "Falha na atualização: " + DownloadService.friendly(e); }
        String result = message;
        runOnUiThread(() -> {
          if (closed.get() || isDestroyed()) return;
          for (int i = 0; i < engines.length; i++)
            statuses[i].setText(engines[i] + " · " + settings.getString("lastTest." + engines[i], "Ainda sem teste"));
          toast(result);
          test.setEnabled(true); update.setEnabled(true); update.setText("Atualizar yt-dlp");
        });
      });
    });
    test.setOnClickListener(v -> {
      test.setEnabled(false);
      update.setEnabled(false);
      String engine = (String)group.findViewById(group.getCheckedRadioButtonId()).getTag();
      int i = java.util.Arrays.asList(engines).indexOf(engine);
      TextView status = statuses[i];
      status.setText(engine + " · Baixando e verificando…");
      for (int row = 0; row < group.getChildCount(); row++) group.getChildAt(row).setEnabled(false);
      task.set(RiffApplication.IO.submit(() -> {
          String result;
          File folder = new File(getCacheDir(), process + "-" + i);
          try {
            if (!folder.mkdirs()) throw new java.io.IOException("Falha ao criar pasta temporária.");
            File audio = new File(folder, "teste.mp3");
            String used = Online.downloadWith(this, engine, url, audio, "mp3", "128K", process,
                (pct, eta, line) -> kotlin.Unit.INSTANCE);
            android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever();
            try {
              reader.setDataSource(audio.getAbsolutePath());
              if (Long.parseLong(reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)) <= 0)
                throw new java.io.IOException("Áudio inválido.");
            } finally { reader.release(); }
            result = Online.AUTO.equals(engine) ? "Funcionou com " + used : "Funcionou";
          } catch (Exception e) {
            result = "Falhou: " + DownloadService.friendly(e);
          } finally {
            File[] leftovers = folder.listFiles();
            if (leftovers != null) for (File file : leftovers) file.delete();
            folder.delete();
          }
          if (closed.get()) return;
          String stamp = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,
              java.text.DateFormat.SHORT, new Locale("pt", "BR")).format(new java.util.Date());
          String report = result + " · " + title + " · " + stamp;
          settings.edit().putString("lastTest." + engine, report).apply();
          runOnUiThread(() -> { if (!closed.get()) status.setText(engine + " · " + report); });
        runOnUiThread(() -> { if (!closed.get()) {
          test.setEnabled(true); update.setEnabled(true);
          for (int row = 0; row < group.getChildCount(); row++) group.getChildAt(row).setEnabled(true);
        } });
      }));
    });
    return dialog;
  }

  private void renderSettings() {
    LinearLayout page = paddedColumn();
    page.addView(heading("Do seu jeito", "Configurações"));
    addSpace(page, 26);
    settingsCard(
        page, "Efeitos sonoros", "Velocidade, tom, equalizador, graves e reverberação", this::effectsDialog);
    addSpace(page, 12);
    LinearLayout lyrics = column();
    lyrics.setPadding(dp(18), dp(12), dp(18), dp(12));
    rounded(lyrics, SURFACE, 22);
    Switch toggle = new Switch(this);
    toggle.setText("Letras on-line");
    toggle.setTextColor(TEXT);
    toggle.setTextSize(16);
    toggle.setChecked(settings.getBoolean("onlineLyrics", true));
    toggle.setOnCheckedChangeListener(
        (v, value) -> settings.edit().putBoolean("onlineLyrics", value).apply());
    lyrics.addView(toggle, size(-1, 48));
    lyrics.addView(text("Buscar no LRCLIB e no Lyrics.ovh pelo título e artista.", 12, MUTED, false));
    page.addView(lyrics);
    addSpace(page, 22);
    settingsCard(
        page,
        "Mecanismo de download",
        "Fonte selecionada: " + settings.getString("downloadEngine", "yt-dlp"),
        this::downloadEngines);
    addSpace(page, 12);
    settingsCard(
        page,
        "Temporizador",
        "Pausar a reprodução após o tempo escolhido",
        () ->
            new AlertDialog.Builder(this)
                .setTitle("Temporizador")
                .setItems(
                    new String[] {"Desativado", "15 minutos", "30 minutos", "60 minutos"},
                    (d, i) -> {
                      settings
                          .edit()
                          .putLong(
                              "sleepUntil",
                              i == 0
                                  ? 0
                                  : System.currentTimeMillis()
                                      + new int[] {0, 15, 30, 60}[i] * 60000L)
                          .apply();
                      effects();
                      toast(i == 0 ? "Temporizador desativado" : "Temporizador ativado");
                    })
                .show());
    addSpace(page, 12);
    settingsCard(
        page,
        "Armazenamento",
        library.offline().size() + " músicas sem internet · armazenamento do aplicativo",
        () ->
            new AlertDialog.Builder(this)
                .setTitle("Onde suas músicas ficam")
                .setMessage(
                    "Os áudios importados e baixados ficam no armazenamento privado. Use a opção"
                        + " Exportar áudio para salvar uma cópia fora do aplicativo. Desinstalar o JNA MUSIC"
                        + " apaga a biblioteca privada, as playlists e as letras.")
                .setPositiveButton("Entendi", null)
                .show());
    addSpace(page, 12);
    settingsCard(
        page,
        "Sobre o JNA MUSIC",
        "1.9 para Android · baseado em rootscripts/riff",
        () ->
            new AlertDialog.Builder(this)
                .setTitle("JNA MUSIC")
                .setMessage(
                    "Versão para Android baseada em rootscripts/riff.\n\n"
                        + "Reprodução: AndroidX Media3\n"
                        + "Busca e downloads: yt-dlp e FFmpeg via youtubedl-android\n"
                        + "Letras: LRCLIB e Lyrics.ovh\n\n"
                        + "Riff para computador: MIT © rootscripts\n"
                        + "Versão Android: GPL-3.0-or-later\n"
                        + "Media3: Apache-2.0\n"
                        + "Distribuição de youtubedl-android e FFmpeg: GPL-3.0\n\n"
                        + "A integração com o Discord e o atualizador para computador estão disponíveis apenas na versão de desktop.")
                .setNeutralButton(
                    "Projeto",
                    (d, w) ->
                        startActivity(
                            new Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/jeancssantos1996-svg/JNA-MUSIC"))))
                .setNegativeButton("Licenças", (d, w) -> showLicenses())
                .setPositiveButton("Concluir", null)
                .show());
    downloadStatus = text("", 12, accent, false);
    page.addView(downloadStatus);
    addSpace(page, 30);
    TextView footer = text("JNA MUSIC\nSua música com você.", 12, MUTED, false);
    footer.setGravity(Gravity.CENTER);
    footer.setLineSpacing(dp(6), 1);
    page.addView(footer);
    body.addView(scroll(page));
  }

  private void settingsCard(LinearLayout target, String title, String subtitle, Runnable action) {
    LinearLayout card = column();
    card.setPadding(dp(18), dp(18), dp(18), dp(18));
    card.addView(text(title, 16, TEXT, true));
    addSpace(card, 5);
    card.addView(text(subtitle, 12, MUTED, false));
    clickable(card, SURFACE, 22, action);
    target.addView(card, size(-1, -2));
  }

  private void toast(String message) {
    if (!isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
  }

  private void showLicenses() {
    try {
      StringBuilder value = new StringBuilder();
      for (String name : new String[] {"NOTICES.txt", "Riff-MIT.txt", "GPL-3.0.txt"}) {
        try (InputStream in = getAssets().open("licenses/" + name)) {
          value.append(new String(Io.read(in), StandardCharsets.UTF_8)).append("\n\n");
        }
      }
      TextView notice = text(value.toString(), 12, MUTED, false);
      notice.setTextIsSelectable(true);
      notice.setPadding(dp(20), dp(16), dp(20), dp(16));
      new AlertDialog.Builder(this)
          .setTitle("Licenças de código aberto")
          .setView(scroll(notice))
          .setPositiveButton("Concluir", null)
          .show();
    } catch (Exception e) {
      error("Licenças indisponíveis", DownloadService.friendly(e));
    }
  }

  private void error(String title, String message) {
    if (!isDestroyed() && !isFinishing())
      new AlertDialog.Builder(this)
          .setTitle(title)
          .setMessage(message)
          .setPositiveButton("OK", null)
          .show();
  }

  @Override
  public void onBackPressed() {
    if (selectedPlaylist != null || selectedAlbum != null) {
      selectedPlaylist = null;
      selectedAlbum = null;
      renderPage();
    } else if (tab != 0) {
      tab = 0;
      renderPage();
    } else super.onBackPressed();
  }
}
