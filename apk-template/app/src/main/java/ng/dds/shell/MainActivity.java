package ng.dds.shell;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.InputStream;
import java.util.ArrayList;

public class MainActivity extends Activity {
  WebView web; FrameLayout root; View splash; ProgressBar bar; long t0 = System.currentTimeMillis(); int minMs = 1500; ValueCallback<Uri[]> chooser;
  PermissionRequest pendingReq; JSONObject cfg = new JSONObject();
  View gate; TextView gateTitle, gateMsg; Button gateBtn; Runnable gateAction;
  boolean needNet, needWifi, needLoc, started = false, pageError = false;
  String startUrl = "", backButton = "history", exitOnBack = "twice", exitMessage = "Press back again to exit", openLinks = "inside";
  long lastBack = 0; int exitMs = 2000;
  ConnectivityManager cm; Handler hd = new Handler();
  String pendingTitle, pendingBody;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    try { InputStream is = getAssets().open("config.json"); byte[] d = new byte[is.available()]; is.read(d); is.close(); cfg = new JSONObject(new String(d, "UTF-8")); } catch (Exception e) {}
    if (cfg.optBoolean("fullscreen", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    if (cfg.optBoolean("keepScreenOn", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    startUrl = cfg.optString("startUrl", "");
    backButton = cfg.optString("backButton", "history");
    exitOnBack = cfg.optString("exitOnBack", "twice");
    exitMessage = cfg.optString("exitMessage", "Press back again to exit");
    exitMs = cfg.optInt("exitMs", 2000);
    openLinks = cfg.optString("openLinks", "inside");
    needNet = cfg.optBoolean("requireInternet", !startUrl.isEmpty());
    needWifi = cfg.optBoolean("requireWifi", false);
    needLoc = cfg.optBoolean("requireLocation", false);
    cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

    root = new FrameLayout(this);
    try { root.setBackgroundColor(Color.parseColor(cfg.optString("background", "#ffffff"))); } catch (Exception e) {}
    web = new WebView(this); root.addView(web, new FrameLayout.LayoutParams(-1, -1));
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(true); s.setAllowContentAccess(true); s.setDatabaseEnabled(true);
    if (cfg.optBoolean("zoom", false)) { s.setSupportZoom(true); s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false); }
    int tz = cfg.optInt("textZoom", 100); if (tz != 100 && tz >= 50 && tz <= 200) s.setTextZoom(tz);
    String ua = cfg.optString("userAgent", ""); if (!ua.isEmpty()) s.setUserAgentString(ua);
    web.addJavascriptInterface(new Bridge(), "DDSNative");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl(); String us = u.toString();
        if (us.startsWith("file:")) return false;
        if (us.startsWith("http")) {
          if (openLinks.equals("browser") && !startUrl.isEmpty()) {
            String h = u.getHost(), sh = Uri.parse(startUrl).getHost();
            if (h != null && sh != null && !h.equals(sh) && !h.endsWith("." + sh)) { try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) {} return true; }
          }
          return false;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) {}
        return true;
      }
      @Override public void onPageStarted(WebView v, String u, android.graphics.Bitmap f) { pageError = false; injectApi(); }
      @Override public void onPageFinished(WebView v, String u) { injectApi(); if (!pageError) hideSplash(); }
      @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
        if (r.isForMainFrame()) { pageError = true; hideSplash(); check(); }
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onProgressChanged(WebView v, int p) { if (bar != null) { bar.setProgress(p); bar.setVisibility(p >= 100 ? View.GONE : View.VISIBLE); } }
      @Override public void onPermissionRequest(final PermissionRequest r) {
        pendingReq = r; ArrayList<String> need = new ArrayList<>();
        for (String x : r.getResources()) {
          if (x.equals(PermissionRequest.RESOURCE_VIDEO_CAPTURE) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
          if (x.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (need.isEmpty()) r.grant(r.getResources()); else requestPermissions(need.toArray(new String[0]), 7);
      }
      @Override public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback cb) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 8);
        cb.invoke(o, true, false);
      }
      @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (chooser != null) chooser.onReceiveValue(null);
        chooser = cb;
        try { startActivityForResult(p.createIntent(), 9); } catch (Exception e) { chooser = null; return false; }
        return true;
      }
    });
    web.setDownloadListener((u, ua2, cd, mt, l) -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) {} });

    String brand = cfg.optString("brand", "#2f8fff");
    if (cfg.optBoolean("loadingBar", true)) {
      try {
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(100);
        bar.getProgressDrawable().setColorFilter(Color.parseColor(brand), PorterDuff.Mode.SRC_IN);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, 8); lp.gravity = Gravity.TOP; root.addView(bar, lp);
      } catch (Exception e) { bar = null; }
    }
    buildGate(brand);
    minMs = cfg.optInt("splashMs", 1500);
    String sp = cfg.optString("splash", "");
    if (!sp.isEmpty()) {
      try {
        FrameLayout box = new FrameLayout(this);
        try { box.setBackgroundColor(Color.parseColor(cfg.optString("splashColor", cfg.optString("background", "#ffffff")))); } catch (Exception e) {}
        ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageDrawable(android.graphics.drawable.Drawable.createFromStream(getAssets().open("splash.png"), null));
        box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (cfg.optBoolean("splashLoader", false)) {
          ProgressBar sp2 = new ProgressBar(this); sp2.getIndeterminateDrawable().setColorFilter(Color.parseColor(brand), PorterDuff.Mode.SRC_IN);
          FrameLayout.LayoutParams lp2 = new FrameLayout.LayoutParams(96, 96); lp2.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; lp2.bottomMargin = 120; box.addView(sp2, lp2);
        }
        splash = box; root.addView(box, new FrameLayout.LayoutParams(-1, -1));
        root.postDelayed(this::hideSplash, Math.max(4000, minMs + 1000));
      } catch (Exception e) { splash = null; }
    }
    setContentView(root);
    String sbc = cfg.optString("statusbarColor", "");
    try { if (!sbc.isEmpty()) getWindow().setStatusBarColor(Color.parseColor(sbc)); } catch (Exception e) {}
    if (cfg.optBoolean("statusbarDark", false)) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    if (Build.VERSION.SDK_INT >= 33 && cfg.optBoolean("notifications", false) && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 11);
    if (needLoc && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 8);
    try {
      cm.registerNetworkCallback(new NetworkRequest.Builder().build(), new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { runOnUiThread(() -> check()); }
        @Override public void onLost(Network n) { runOnUiThread(() -> check()); }
      });
    } catch (Exception e) {}
    check();
    hd.postDelayed(poll, 2000);
  }

  Runnable poll = new Runnable() { @Override public void run() { check(); hd.postDelayed(this, 2000); } };

  // ---------- gate: a screen that waits until Wi-Fi / internet / location is on, then continues by itself ----------
  void buildGate(String brand) {
    LinearLayout g = new LinearLayout(this); g.setOrientation(LinearLayout.VERTICAL); g.setGravity(Gravity.CENTER); g.setPadding(60, 60, 60, 60);
    int bgc = Color.parseColor("#0a0f1a"); try { bgc = Color.parseColor(cfg.optString("background", "#0a0f1a")); } catch (Exception e) {}
    g.setBackgroundColor(bgc);
    boolean light = (Color.red(bgc) * 299 + Color.green(bgc) * 587 + Color.blue(bgc) * 114) / 1000 > 140;
    int tc = light ? Color.parseColor("#101828") : Color.parseColor("#eaf2ff");
    gateTitle = new TextView(this); gateTitle.setTextSize(22); gateTitle.setTextColor(tc); gateTitle.setGravity(Gravity.CENTER);
    gateMsg = new TextView(this); gateMsg.setTextSize(15); gateMsg.setTextColor(tc); gateMsg.setAlpha(0.75f); gateMsg.setGravity(Gravity.CENTER); gateMsg.setPadding(0, 20, 0, 30);
    ProgressBar pb = new ProgressBar(this); try { pb.getIndeterminateDrawable().setColorFilter(Color.parseColor(brand), PorterDuff.Mode.SRC_IN); } catch (Exception e) {}
    gateBtn = new Button(this); gateBtn.setAllCaps(false);
    gateBtn.setOnClickListener(v -> { if (gateAction != null) gateAction.run(); });
    g.addView(gateTitle); g.addView(gateMsg); g.addView(pb, new LinearLayout.LayoutParams(110, 110)); g.addView(gateBtn);
    gate = g; gate.setVisibility(View.GONE); root.addView(gate, new FrameLayout.LayoutParams(-1, -1));
  }

  boolean online() { try { NetworkInfo ni = cm.getActiveNetworkInfo(); return ni != null && ni.isConnected(); } catch (Exception e) { return true; } }
  boolean onWifi() { try { Network n = cm.getActiveNetwork(); NetworkCapabilities c = cm.getNetworkCapabilities(n); return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI); } catch (Exception e) { return true; } }
  boolean locOn() {
    try {
      LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
      return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    } catch (Exception e) { return true; }
  }
  void showGate(String t, String m, String btn, Runnable act) {
    gateTitle.setText(t); gateMsg.setText(m); gateAction = act;
    if (btn == null) gateBtn.setVisibility(View.GONE); else { gateBtn.setVisibility(View.VISIBLE); gateBtn.setText(btn); }
    gate.setVisibility(View.VISIBLE); hideSplash();
  }
  void openSettings(String action) { try { startActivity(new Intent(action)); } catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception e2) {} } }

  void check() {
    if (needNet && !online()) { showGate(cfg.optString("offlineTitle", "No internet"), cfg.optString("offlineMessage", "Connect to the internet to continue. This app will open by itself when you are back online."), "Open network settings", () -> openSettings(Settings.ACTION_WIRELESS_SETTINGS)); return; }
    if (needWifi && !onWifi()) { showGate("Wi-Fi needed", "Connect to Wi-Fi to continue. This app will open by itself once you are connected.", "Open Wi-Fi settings", () -> openSettings(Settings.ACTION_WIFI_SETTINGS)); return; }
    if (needLoc && !locOn()) { showGate("Turn on location", "This app needs your location. Turn it on and the app will continue by itself.", "Open location settings", () -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); return; }
    if (needLoc && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { showGate("Allow location", "Allow location access so the app can continue.", "Allow", () -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 8)); return; }
    if (pageError && started) {
      if (!online()) { showGate("Page did not load", "Waiting for your connection. The page will load by itself.", null, null); return; }
      pageError = false; gate.setVisibility(View.GONE); web.reload(); return;
    }
    gate.setVisibility(View.GONE);
    if (!started) { started = true; web.loadUrl(startUrl.isEmpty() ? "file:///android_asset/www/index.html" : startUrl); }
  }

  // ---------- tools a web page can use: window.DDS.* and normal browser calls ----------
  void injectApi() {
    String js = "(function(){if(window.__ddsInit)return;window.__ddsInit=1;var D=window.DDSNative;if(!D)return;"
      + "window.DDS={toast:function(m){D.toast(String(m))},vibrate:function(ms){D.vibrate(ms|0||50)},share:function(t,u){D.share(String(t||'')+(u?' '+u:''))},copy:function(t){D.copy(String(t))},paste:function(){return D.paste()},notify:function(t,b){D.notify(String(t),String(b||''))},open:function(u){D.openUrl(String(u))},online:function(){return D.isOnline()},exit:function(){D.exit()},keepAwake:function(o){D.keepAwake(!!o)},statusBar:function(c,d){D.statusBar(String(c),!!d)},info:function(){try{return JSON.parse(D.appInfo())}catch(e){return{}}}};"
      + "try{navigator.vibrate=function(p){D.vibrate(Array.isArray(p)?(p[0]|0):(p|0));return true}}catch(e){}"
      + "try{navigator.share=function(o){o=o||{};D.share([o.title,o.text,o.url].filter(Boolean).join(' '));return Promise.resolve()}}catch(e){}"
      + "try{Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:function(t){D.copy(String(t));return Promise.resolve()},readText:function(){return Promise.resolve(D.paste())}}})}catch(e){}"
      + "try{var N=function(t,o){o=o||{};D.notify(String(t),String(o.body||''))};N.permission='granted';N.requestPermission=function(cb){if(cb)cb('granted');return Promise.resolve('granted')};window.Notification=N}catch(e){}"
      + "})();";
    web.evaluateJavascript(js, null);
  }

  class Bridge {
    @JavascriptInterface public void toast(final String m) { runOnUiThread(() -> Toast.makeText(MainActivity.this, m, Toast.LENGTH_SHORT).show()); }
    @JavascriptInterface public void vibrate(int ms) { try { Vibrator vb = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE); if (vb != null) vb.vibrate(Math.max(10, Math.min(ms, 2000))); } catch (Exception e) {} }
    @JavascriptInterface public void share(final String t) { runOnUiThread(() -> { try { Intent i = new Intent(Intent.ACTION_SEND); i.setType("text/plain"); i.putExtra(Intent.EXTRA_TEXT, t); startActivity(Intent.createChooser(i, "Share")); } catch (Exception e) {} }); }
    @JavascriptInterface public void copy(String t) { try { ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE); c.setPrimaryClip(ClipData.newPlainText("text", t)); } catch (Exception e) {} }
    @JavascriptInterface public String paste() { try { ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE); ClipData d = c.getPrimaryClip(); if (d != null && d.getItemCount() > 0) return String.valueOf(d.getItemAt(0).coerceToText(MainActivity.this)); } catch (Exception e) {} return ""; }
    @JavascriptInterface public void notify(final String t, final String b) { runOnUiThread(() -> showNotification(t, b)); }
    @JavascriptInterface public void openUrl(final String u) { runOnUiThread(() -> { try { if (u.startsWith("http") || u.startsWith("tel:") || u.startsWith("mailto:") || u.startsWith("geo:") || u.startsWith("sms:")) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) {} }); }
    @JavascriptInterface public boolean isOnline() { return online(); }
    @JavascriptInterface public void exit() { runOnUiThread(() -> finish()); }
    @JavascriptInterface public void keepAwake(final boolean on) { runOnUiThread(() -> { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }); }
    @JavascriptInterface public void statusBar(final String c, final boolean darkIcons) { runOnUiThread(() -> { try { getWindow().setStatusBarColor(Color.parseColor(c)); getWindow().getDecorView().setSystemUiVisibility(darkIcons ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0); } catch (Exception e) {} }); }
    @JavascriptInterface public String appInfo() { try { JSONObject o = new JSONObject(); o.put("package", getPackageName()); o.put("version", getPackageManager().getPackageInfo(getPackageName(), 0).versionName); o.put("android", Build.VERSION.SDK_INT); o.put("online", online()); return o.toString(); } catch (Exception e) { return "{}"; } }
  }

  void showNotification(String t, String b) {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
      pendingTitle = t; pendingBody = b; requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 11); return;
    }
    try {
      NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      String ch = "dds_main";
      if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(ch, "Notifications", NotificationManager.IMPORTANCE_DEFAULT));
      Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
      Intent in = new Intent(this, MainActivity.class); in.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi = PendingIntent.getActivity(this, 0, in, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      nb.setContentTitle(t).setContentText(b).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true).setContentIntent(pi);
      nm.notify((int) (System.currentTimeMillis() & 0xfffffff), nb.build());
    } catch (Exception e) {}
  }

  // ---------- back button ----------
  @Override public void onBackPressed() {
    if (gate.getVisibility() == View.VISIBLE) { super.onBackPressed(); return; }
    web.evaluateJavascript("(function(){try{return window.ddsOnBack?(window.ddsOnBack()===true):false}catch(e){return false}})()", v -> {
      if ("true".equals(v)) return;
      doBack();
    });
  }
  void doBack() {
    if (backButton.equals("exit")) { finish(); return; }
    if (backButton.equals("home")) {
      WebBackForwardList l = web.copyBackForwardList();
      if (l.getCurrentIndex() > 0) { web.goBackOrForward(-l.getCurrentIndex()); return; }
    } else if (web.canGoBack()) { web.goBack(); return; }
    if (exitOnBack.equals("once")) { finish(); return; }
    long n = System.currentTimeMillis();
    if (n - lastBack < exitMs) { finish(); return; }
    lastBack = n; Toast.makeText(this, exitMessage, Toast.LENGTH_SHORT).show();
  }

  void hideSplash() {
    if (splash != null) {
      long wait = minMs - (System.currentTimeMillis() - t0);
      if (wait > 0) { root.postDelayed(this::hideSplash, wait); return; } final View v = splash; splash = null; v.animate().alpha(0).setDuration(350).withEndAction(() -> root.removeView(v)).start(); }
  }
  @Override protected void onResume() { super.onResume(); if (gate != null) check(); }
  @Override protected void onDestroy() { super.onDestroy(); hd.removeCallbacks(poll); }
  @Override public void onRequestPermissionsResult(int c, String[] p, int[] g) {
    if (pendingReq != null) { try { pendingReq.grant(pendingReq.getResources()); } catch (Exception e) {} pendingReq = null; }
    if (c == 11 && pendingTitle != null) { String t = pendingTitle, b = pendingBody; pendingTitle = null; pendingBody = null; if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) showNotification(t, b); }
    check();
  }
  @Override protected void onActivityResult(int rc, int res, Intent d) {
    if (rc == 9 && chooser != null) { chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, d)); chooser = null; }
  }
}
