package com.chaturtrader.teleprompter;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int REQ_PERMS = 7;
    private static final int REQ_FILE = 8;
    private ValueCallback<Uri[]> fileCb;
    private PermissionRequest pendingReq;
    private static final String START_URL = "https://appassets.androidplatform.net/assets/index.html";

    private WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private AudioManager audio;
    private boolean muted = false;
    private boolean paused = false;
    private boolean listening = false;

    private OutputStream recOut;
    private Uri recUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        web.setBackgroundColor(0xFF07112A);
        setContentView(web);
        goImmersive();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                main.post(() -> {
                    if (needPerms()) {
                        pendingReq = request;
                        askPerms();
                    } else {
                        request.grant(request.getResources());
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                boolean images = true;
                String[] acc = params.getAcceptTypes();
                if (acc == null || acc.length == 0) images = false;
                else for (String a : acc) for (String one : a.split(",")) { if (!one.trim().startsWith("image/")) images = false; }
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(images ? "image/*" : "*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Choose file"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidApp");

        if (needPerms()) {
            askPerms();
        }
        web.loadUrl(START_URL);
    }

    private boolean needPerms() {
        return checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
    }

    private boolean asked = false;

    private void askPerms() {
        boolean blocked = asked
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
        if (blocked) {
            // user chose "Don't allow" before: Android will not show the popup again, open app settings
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null));
                startActivity(i);
                android.widget.Toast.makeText(this, "Permissions > Camera & Microphone > Allow", android.widget.Toast.LENGTH_LONG).show();
            } catch (Exception ignored) { }
            if (pendingReq != null) { pendingReq.deny(); pendingReq = null; }
            return;
        }
        asked = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMS) return;
        boolean camGranted = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        if (pendingReq != null) {
            if (camGranted) pendingReq.grant(pendingReq.getResources()); else pendingReq.deny();
            pendingReq = null;
        }
        if (camGranted) web.evaluateJavascript("window.camRetry&&camRetry()", null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE || fileCb == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                result = new Uri[n];
                for (int k = 0; k < n; k++) result[k] = data.getClipData().getItemAt(k).getUri();
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCb.onReceiveValue(result);
        fileCb = null;
    }

    private Uri saveBytes(String name, String mime, byte[] bytes) throws Exception {
        ContentResolver cr = getContentResolver();
        ContentValues v = new ContentValues();
        Uri coll;
        if (mime != null && mime.startsWith("image/")) {
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Images.Media.MIME_TYPE, mime);
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ChaturTrader");
            coll = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        } else {
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
            v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/ChaturTrader");
            coll = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        }
        Uri u = cr.insert(coll, v);
        if (u == null) throw new Exception("insert failed");
        try (OutputStream o = cr.openOutputStream(u)) { o.write(bytes); }
        return u;
    }

    @SuppressWarnings("deprecation")
    private void goImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) goImmersive();
    }

    @Override
    protected void onPause() {
        super.onPause();
        paused = true;
        stopListening(false);
        setMuted(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        paused = false;
        // let the page restart voice if it wants it
        send("end", "");
        // came back from Settings: try the camera again
        if (web != null && !needPerms()) web.evaluateJavascript("window.camRetry&&camRetry()", null);
    }

    @Override
    protected void onDestroy() {
        setMuted(false);
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.__appBack?window.__appBack():false", value -> {
            if (!"true".equals(value)) MainActivity.super.onBackPressed();
        });
    }

    /* ---------- speech ---------- */

    private void send(String ev, String text) {
        final String js = "window.__ns&&window.__ns('" + ev + "'," + JSONObject.quote(text == null ? "" : text) + ")";
        main.post(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    private void setMuted(boolean m) {
        if (muted == m || audio == null) return;
        int dir = m ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
        int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM};
        for (int st : streams) {
            try { audio.adjustStreamVolume(st, dir, 0); } catch (Exception ignored) { }
        }
        muted = m;
    }

    private void startListening(String lang) {
        if (paused) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { send("error", "not-supported"); send("end", ""); return; }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(listener);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 10000L);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        setMuted(true);
        try {
            listening = true;
            recognizer.startListening(i);
        } catch (Exception e) {
            listening = false;
            send("error", "aborted");
            send("end", "");
        }
    }

    private void stopListening(boolean notify) {
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
        }
        boolean was = listening;
        listening = false;
        setMuted(false);
        if (notify && was) send("end", "");
    }

    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (r == null || r.isEmpty()) ? "" : r.get(0);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) { send("start", ""); }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rmsdB) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { }
        @Override public void onEvent(int eventType, Bundle params) { }

        @Override public void onPartialResults(Bundle partialResults) {
            String t = first(partialResults);
            if (!t.isEmpty()) send("partial", t);
        }

        @Override public void onResults(Bundle results) {
            listening = false;
            String t = first(results);
            if (!t.isEmpty()) send("result", t);
            send("end", "");
        }

        @Override public void onError(int error) {
            listening = false;
            String code;
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: code = "no-speech"; break;
                case SpeechRecognizer.ERROR_AUDIO: code = "audio-capture"; break;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: code = "network"; break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: code = "not-allowed"; break;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    code = "busy";
                    try { recognizer.cancel(); } catch (Exception ignored) { }
                    break;
                default: code = "aborted";
            }
            send("error", code);
            send("end", "");
        }
    };

    /* ---------- bridge for the page ---------- */

    private class Bridge {
        @JavascriptInterface public boolean isApp() { return true; }

        @JavascriptInterface public void askCamera() {
            main.post(() -> askPerms());
        }

        @JavascriptInterface public void speechStart(final String lang) {
            main.post(() -> startListening(lang == null || lang.isEmpty() ? "hi-IN" : lang));
        }

        @JavascriptInterface public void speechStop() {
            main.post(() -> stopListening(true));
        }

        @JavascriptInterface public synchronized String recBegin(String name, String mime) {
            try {
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Video.Media.MIME_TYPE, mime);
                v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ChaturTrader");
                v.put(MediaStore.Video.Media.IS_PENDING, 1);
                recUri = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                if (recUri == null) return "";
                recOut = new BufferedOutputStream(cr.openOutputStream(recUri), 1 << 20);
                return recUri.toString();
            } catch (Exception e) {
                recOut = null;
                recUri = null;
                return "";
            }
        }

        @JavascriptInterface public synchronized boolean recChunk(String b64) {
            if (recOut == null) return false;
            try {
                recOut.write(Base64.decode(b64, Base64.DEFAULT));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface public synchronized String recEnd() {
            if (recOut == null || recUri == null) return "";
            try {
                recOut.flush();
                recOut.close();
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(recUri, v, null, null);
                String u = recUri.toString();
                recOut = null;
                recUri = null;
                return u;
            } catch (Exception e) {
                recOut = null;
                return "";
            }
        }

        @JavascriptInterface public String saveFile(String name, String mime, String b64) {
            try { return saveBytes(name, mime, Base64.decode(b64, Base64.DEFAULT)).toString(); }
            catch (Exception e) { return ""; }
        }

        @JavascriptInterface public boolean shareFile(String name, String mime, String b64) {
            try {
                final Uri u = saveBytes(name, mime, Base64.decode(b64, Base64.DEFAULT));
                final String type = mime == null || mime.isEmpty() ? "*/*" : mime;
                main.post(() -> {
                    try {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType(type);
                        send.putExtra(Intent.EXTRA_STREAM, u);
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send, "Share"));
                    } catch (Exception ignored) { }
                });
                return true;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void deleteVideo(final String uri) {
            try { getContentResolver().delete(Uri.parse(uri), null, null); } catch (Exception ignored) { }
        }

        @JavascriptInterface public void share(final String uri) {
            main.post(() -> {
                try {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("video/*");
                    send.putExtra(Intent.EXTRA_STREAM, Uri.parse(uri));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(send, "Share video"));
                } catch (Exception ignored) { }
            });
        }
    }
}
