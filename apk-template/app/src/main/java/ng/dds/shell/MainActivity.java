package ng.dds.shell;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import org.json.JSONObject;
import java.io.InputStream;
import java.util.ArrayList;

public class MainActivity extends Activity {
  WebView web; FrameLayout root; View splash; ProgressBar bar; long t0 = System.currentTimeMillis(); int minMs = 1500; ValueCallback<Uri[]> chooser;
  PermissionRequest pendingReq; JSONObject cfg = new JSONObject();

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    try { InputStream is = getAssets().open("config.json"); byte[] d = new byte[is.available()]; is.read(d); is.close(); cfg = new JSONObject(new String(d, "UTF-8")); } catch (Exception e) {}
    if (cfg.optBoolean("fullscreen", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    root = new FrameLayout(this);
    try { root.setBackgroundColor(Color.parseColor(cfg.optString("background", "#ffffff"))); } catch (Exception e) {}
    web = new WebView(this); root.addView(web, new FrameLayout.LayoutParams(-1, -1));
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(true); s.setAllowContentAccess(true); s.setDatabaseEnabled(true);
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String u = r.getUrl().toString();
        if (u.startsWith("http") || u.startsWith("file:")) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception e) {}
        return true;
      }
      @Override public void onPageFinished(WebView v, String u) { hideSplash(); }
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
    web.setDownloadListener((u, ua, cd, mt, l) -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception e) {} });
    String brand = cfg.optString("brand", "#2f8fff");
    if (cfg.optBoolean("loadingBar", true)) {
      try {
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(100);
        bar.getProgressDrawable().setColorFilter(Color.parseColor(brand), PorterDuff.Mode.SRC_IN);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, 8); lp.gravity = Gravity.TOP; root.addView(bar, lp);
      } catch (Exception e) { bar = null; }
    }
    minMs = cfg.optInt("splashMs", 1500);
    String sp = cfg.optString("splash", "");
    if (!sp.isEmpty()) {
      try {
        FrameLayout box = new FrameLayout(this);
        try { box.setBackgroundColor(Color.parseColor(cfg.optString("splashColor", cfg.optString("background", "#ffffff")))); } catch (Exception e) {}
        ImageView iv = new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageDrawable(android.graphics.drawable.Drawable.createFromStream(getAssets().open("splash.png"), null));
        box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (cfg.optBoolean("splashLoader", true)) {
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
    String url = cfg.optString("startUrl", "");
    web.loadUrl(url.isEmpty() ? "file:///android_asset/www/index.html" : url);
  }
  void hideSplash() {
    if (splash != null) {
      long wait = minMs - (System.currentTimeMillis() - t0);
      if (wait > 0) { root.postDelayed(this::hideSplash, wait); return; } final View v = splash; splash = null; v.animate().alpha(0).setDuration(350).withEndAction(() -> root.removeView(v)).start(); }
  }
  @Override public void onRequestPermissionsResult(int c, String[] p, int[] g) {
    if (pendingReq != null) { try { pendingReq.grant(pendingReq.getResources()); } catch (Exception e) {} pendingReq = null; }
  }
  @Override protected void onActivityResult(int rc, int res, Intent d) {
    if (rc == 9 && chooser != null) { chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, d)); chooser = null; }
  }
  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
