package com.practro.app;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.webkit.WebViewAssetLoader;
import java.io.File;
import java.nio.file.Files;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class MainActivity extends Activity {
  private static final int REQ_FILE = 2;
  private WebView web;
  private ValueCallback<Uri[]> fileCb;
  private TextToSpeech tts;
  private boolean ttsReady = false;
  private volatile boolean voiceWanted = false, voiceStarted = false;
  private static final String[] WORDS = {"1","2","3","4","5","6","7","8","9","10","11","12","13","14","15","16","and"};

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().setStatusBarColor(Color.parseColor("#14111b"));
    getWindow().setNavigationBarColor(Color.parseColor("#14111b"));

    tts = new TextToSpeech(this, status -> {
      if (status == TextToSpeech.SUCCESS) {
        tts.setLanguage(Locale.getDefault());
        tts.setSpeechRate(1.7f);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
          @Override public void onStart(String id) { }
          @Override public void onDone(String id) { if (id.startsWith("v_")) pushClip(id.substring(2)); }
          @Override public void onError(String id) { }
        });
        ttsReady = true;
        maybeMakeVoice();
      }
    });

    final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();

    web = new WebView(this);
    web.setBackgroundColor(Color.parseColor("#14111b"));
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setAllowFileAccess(false);
    web.addJavascriptInterface(new Bridge(), "Android");

    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        return loader.shouldInterceptRequest(r.getUrl());
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if ("appassets.androidplatform.net".equals(u.getHost())) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) {}
        return true;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (fileCb != null) fileCb.onReceiveValue(null);
        fileCb = cb;
        try {
          Intent i = new Intent(Intent.ACTION_GET_CONTENT);
          i.addCategory(Intent.CATEGORY_OPENABLE);
          i.setType("*/*");
          startActivityForResult(Intent.createChooser(i, "Choose backup"), REQ_FILE);
        } catch (Exception e) { fileCb = null; return false; }
        return true;
      }
    });
    setContentView(web);
    if (b != null) web.restoreState(b);
    else web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
  }

  @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

  @Override protected void onActivityResult(int code, int result, Intent data) {
    if (code == REQ_FILE && fileCb != null) {
      fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
      fileCb = null;
    }
  }

  @Override public void onBackPressed() {
    web.evaluateJavascript("(function(){var l=document.getElementById('live');if(l&&!l.hidden){l.hidden=true;return 1}return 0})()",
        v -> { if (!"1".equals(v)) MainActivity.super.onBackPressed(); });
  }

  @Override protected void onDestroy() {
    if (tts != null) tts.shutdown();
    if (web != null) web.destroy();
    super.onDestroy();
  }

  private File clipFile(String w) {
    return new File(getCacheDir(), "voice_" + Locale.getDefault().toLanguageTag() + "_" + w + ".wav");
  }

  private void pushClip(String w) {
    try {
      File f = clipFile(w);
      if (!f.exists() || f.length() < 100) return;
      final String js = "window.__voice&&window.__voice('" + w + "','" + Base64.encodeToString(Files.readAllBytes(f.toPath()), Base64.NO_WRAP) + "')";
      runOnUiThread(() -> web.evaluateJavascript(js, null));
    } catch (Exception e) { }
  }

  private synchronized void maybeMakeVoice() {
    if (!ttsReady || !voiceWanted || voiceStarted) return;
    voiceStarted = true;
    boolean need = false;
    for (String w : WORDS) {
      if (clipFile(w).exists() && clipFile(w).length() > 100) pushClip(w);
      else need = true;
    }
    if (!need) return;
    tts.setSpeechRate(1.35f);
    for (String w : WORDS) {
      File f = clipFile(w);
      if (f.exists() && f.length() > 100) continue;
      tts.synthesizeToFile(w, null, f, "v_" + w);
    }
    tts.setSpeechRate(1.7f);
  }

  private class Bridge {
    @JavascriptInterface public void prepareVoice() {
      voiceWanted = true;
      voiceStarted = false;
      runOnUiThread(MainActivity.this::maybeMakeVoice);
    }

    @JavascriptInterface public void setPlaying(boolean on) { }

    @JavascriptInterface public void keepAwake(final boolean on) {
      runOnUiThread(() -> {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      });
    }

    @JavascriptInterface public void speak(String text) {
      if (ttsReady && text != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "practro");
    }

    @JavascriptInterface public void saveFile(String name, String data) {
      String msg;
      try {
        byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 29) {
          ContentValues cv = new ContentValues();
          cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
          cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
          cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
          Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
          try (OutputStream os = getContentResolver().openOutputStream(uri)) { os.write(bytes); }
          msg = "Backup saved to Downloads";
        } else {
          File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
          File f = new File(dir, name);
          try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
          msg = "Backup saved to " + f.getAbsolutePath();
        }
      } catch (Exception e) { msg = "Couldn't save the backup"; }
      final String m = msg;
      runOnUiThread(() -> Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show());
    }
  }
}
