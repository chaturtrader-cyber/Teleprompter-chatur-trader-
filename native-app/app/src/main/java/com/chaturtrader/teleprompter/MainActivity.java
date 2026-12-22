package com.chaturtrader.teleprompter;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Layout;
import android.text.Spannable;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executor;

public class MainActivity extends ComponentActivity implements VoiceFollower.Listener {

    private static final int REQ_PERMS = 11;
    private static final int REQ_OPEN_TXT = 12;
    private static final String SAMPLE =
            "नमस्कार दोस्तों, चतुर ट्रेडर में आपका स्वागत है। यह आपका नया वॉइस टेलीप्रॉम्प्टर है। "
                    + "जैसे-जैसे आप बोलेंगे, स्क्रिप्ट अपने आप आगे बढ़ेगी। "
                    + "अपनी स्क्रिप्ट डालने के लिए नीचे Script बटन दबाइए, स्क्रिप्ट पेस्ट कीजिए और Save दबाइए। "
                    + "रिकॉर्ड करने के लिए लाल बटन दबाइए। वीडियो गैलरी में Movies, ChaturTrader फ़ोल्डर में सेव होगी।";

    private SharedPreferences sp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Executor exec;

    // settings
    private int fs, ph, focus, speed, dim, cd;
    private float lh;
    private boolean mirror, showCam, fill, showHeard, voiceMode, front;
    private String res, lang, script;

    // views
    private FrameLayout root, prompterBox, sheetHost;
    private PreviewView previewView;
    private ScrollView scroll;
    private TextView tv, statusText, heardText, speedText, countText, recLabel;
    private View statusDot, readLine;
    private LinearLayout topBar, bottomWrap, heardBar, speedGroup;
    private TextView segVoice, segAuto;
    private FrameLayout playBtn, recBtn;
    private ImageView playIcon, showBtn;
    private View recInner;
    private boolean hidden = false;

    // engine
    private final ScriptTracker tracker = new ScriptTracker();
    private VoiceFollower voice;
    private final ForegroundColorSpan doneSpan = new ForegroundColorSpan(0x66FFFFFF);
    private final ForegroundColorSpan curSpan = new ForegroundColorSpan(Ui.GOLD);
    private ValueAnimator scrollAnim;
    private boolean autoPlaying = false, voiceWanted = false;
    private long lastFrame = 0;
    private float autoAcc = 0;

    // camera
    private ProcessCameraProvider provider;
    private VideoCapture<Recorder> videoCapture;
    private Recording recording;
    private boolean recStarting = false;
    private Uri lastVideo;
    private String lastName = "";
    private long recSecs = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui.init(this);
        exec = ContextCompat.getMainExecutor(this);
        sp = getSharedPreferences("ctp", MODE_PRIVATE);
        loadSettings();
        voice = new VoiceFollower(this, this);
        buildUi();
        handleShare(getIntent());
        applyAll();
        if (needPerms()) {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
        } else {
            startCamera();
            if (voiceMode) startVoice();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    private void handleShare(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (t != null && t.length() > 0) {
            script = t.toString();
            sp.edit().putString("script", script).apply();
            setScript();
            toast("Script loaded");
        }
    }

    /* ======================= settings ======================= */

    private void loadSettings() {
        fs = sp.getInt("fs", 34);
        lh = sp.getFloat("lh", 1.35f);
        ph = sp.getInt("ph", 46);
        focus = sp.getInt("focus", 22);
        speed = sp.getInt("speed", 50);
        dim = sp.getInt("dim", 55);
        cd = sp.getInt("cd", 3);
        mirror = sp.getBoolean("mirror", false);
        showCam = sp.getBoolean("cam", true);
        fill = sp.getBoolean("fill", true);
        showHeard = sp.getBoolean("heard", true);
        voiceMode = sp.getBoolean("voice", true);
        front = sp.getBoolean("front", true);
        res = sp.getString("res", "1080");
        lang = sp.getString("lang", "hi-IN");
        script = sp.getString("script", SAMPLE);
    }

    private void save() {
        sp.edit().putInt("fs", fs).putFloat("lh", lh).putInt("ph", ph).putInt("focus", focus)
                .putInt("speed", speed).putInt("dim", dim).putInt("cd", cd)
                .putBoolean("mirror", mirror).putBoolean("cam", showCam).putBoolean("fill", fill)
                .putBoolean("heard", showHeard).putBoolean("voice", voiceMode).putBoolean("front", front)
                .putString("res", res).putString("lang", lang).apply();
    }

    private int dp(float v) { return Ui.dp(this, v); }

    /* ======================= UI ======================= */

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.NAVY);
        setContentView(root);

        previewView = new PreviewView(this);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(previewView, new FrameLayout.LayoutParams(-1, -1));

        // ---------- prompter ----------
        prompterBox = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(36));
        tv = new TextView(this);
        tv.setTextColor(Ui.WHITE);
        tv.setTypeface(Ui.deva);
        tv.setShadowLayer(10, 0, 3, 0xCC000000);
        tv.setPadding(dp(22), 0, dp(22), 0);
        scroll.addView(tv, new FrameLayout.LayoutParams(-1, -2));
        prompterBox.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        readLine = new View(this);
        GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00F2C14E, 0xFFF2C14E, 0xFFF2C14E, 0x00F2C14E});
        readLine.setBackground(lg);
        prompterBox.addView(readLine, new FrameLayout.LayoutParams(-1, dp(2)));

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (hidden) setHidden(false);
                return true;
            }
        });
        scroll.setOnTouchListener((v, e) -> {
            gd.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN && scrollAnim != null) scrollAnim.cancel();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                main.postDelayed(this::syncFromScroll, 450);
            }
            return false;
        });
        root.addView(prompterBox);

        // ---------- top bar ----------
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable topBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF207112A, 0x9907112A, 0x0007112A});
        topBar.setBackground(topBg);

        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(Ui.round(Ui.WHITE, dp(14), Ui.GOLD, dp(1.5f)));
        badge.setPadding(dp(5), dp(3), dp(5), dp(3));
        badge.setElevation(dp(4));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_white);
        logo.setAdjustViewBounds(true);
        badge.addView(logo, new FrameLayout.LayoutParams(-2, dp(42)));
        topBar.addView(badge);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = Ui.text(this, "CHATUR TRADER", 16, Ui.WHITE, Ui.brand);
        t1.setLetterSpacing(0.04f);
        TextView t2 = Ui.text(this, "VOICE TELEPROMPTER", 10.5f, Ui.GOLD, Ui.brand);
        t2.setLetterSpacing(0.12f);
        titles.addView(t1);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(-2, -2);
        t2lp.topMargin = dp(4);
        titles.addView(t2, t2lp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
        tlp.leftMargin = dp(12);
        topBar.addView(titles, tlp);

        LinearLayout chip = new LinearLayout(this);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(12), dp(8), dp(14), dp(8));
        chip.setBackground(Ui.round(0xCC07112A, dp(30), Ui.LINE, dp(1)));
        statusDot = new View(this);
        statusDot.setBackground(Ui.round(Ui.GOLD, dp(6), 0, 0));
        chip.addView(statusDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        statusText = Ui.text(this, "Ready", 13, Ui.WHITE, Ui.brandBold);
        statusText.setSingleLine(true);
        statusText.setMaxWidth(dp(150));
        statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = dp(8);
        chip.addView(statusText, slp);
        topBar.addView(chip);
        root.addView(topBar, Ui.frame(-1, -2, Gravity.TOP));

        // ---------- bottom ----------
        bottomWrap = new LinearLayout(this);
        bottomWrap.setOrientation(LinearLayout.VERTICAL);
        bottomWrap.setPadding(dp(12), 0, dp(12), dp(12));

        heardBar = new LinearLayout(this);
        heardBar.setGravity(Gravity.CENTER_VERTICAL);
        heardBar.setPadding(dp(16), dp(10), dp(16), dp(10));
        heardBar.setBackground(Ui.round(0xCC07112A, dp(30), Ui.LINE, dp(1)));
        TextView hl = Ui.text(this, "HEARD", 11, Ui.GOLD, Ui.brand);
        hl.setLetterSpacing(0.12f);
        heardBar.addView(hl);
        heardText = Ui.text(this, "—", 14, Ui.MUTED, Ui.deva);
        heardText.setSingleLine(true);
        heardText.setEllipsize(android.text.TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, -2, 1);
        hlp.leftMargin = dp(12);
        heardBar.addView(heardText, hlp);
        LinearLayout.LayoutParams hbl = new LinearLayout.LayoutParams(-1, -2);
        hbl.bottomMargin = dp(8);
        bottomWrap.addView(heardBar, hbl);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(10));
        card.setBackground(Ui.round(Ui.PANEL, dp(26), 0x55F2C14E, dp(1)));
        card.setElevation(dp(8));

        // row 1: mode + speed + font
        LinearLayout r1 = new LinearLayout(this);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(Ui.round(0x14FFFFFF, dp(50), Ui.LINE, dp(1)));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        segVoice = Ui.pill(this, "Voice", true);
        segAuto = Ui.pill(this, "Auto", false);
        seg.addView(segVoice);
        seg.addView(segAuto);
        segVoice.setOnClickListener(v -> setMode(true));
        segAuto.setOnClickListener(v -> setMode(false));
        r1.addView(seg);
        r1.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

        speedGroup = new LinearLayout(this);
        speedGroup.setGravity(Gravity.CENTER_VERTICAL);
        TextView sDn = Ui.pill(this, "−", false);
        TextView sUp = Ui.pill(this, "+", false);
        speedText = Ui.text(this, "50", 16, Ui.GOLD, Ui.brand);
        speedText.setGravity(Gravity.CENTER);
        speedGroup.addView(sDn);
        speedGroup.addView(speedText, new LinearLayout.LayoutParams(dp(40), -2));
        speedGroup.addView(sUp);
        sDn.setOnClickListener(v -> { speed = Math.max(5, speed - 5); save(); applySpeed(); });
        sUp.setOnClickListener(v -> { speed = Math.min(200, speed + 5); save(); applySpeed(); });
        r1.addView(speedGroup);
        r1.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        TextView aDn = Ui.pill(this, "A−", false);
        TextView aUp = Ui.pill(this, "A+", false);
        aDn.setOnClickListener(v -> { fs = Math.max(18, fs - 2); save(); applyText(); });
        aUp.setOnClickListener(v -> { fs = Math.min(80, fs + 2); save(); applyText(); });
        r1.addView(aDn);
        LinearLayout.LayoutParams aul = new LinearLayout.LayoutParams(-2, -2);
        aul.leftMargin = dp(6);
        r1.addView(aUp, aul);
        card.addView(r1);

        // row 2: buttons
        LinearLayout r2 = new LinearLayout(this);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        r2.setPadding(0, dp(12), 0, 0);
        LinearLayout bScript = Ui.iconButton(this, R.drawable.ic_script, "Script");
        LinearLayout bRestart = Ui.iconButton(this, R.drawable.ic_restart, "Restart");
        LinearLayout bFlip = Ui.iconButton(this, R.drawable.ic_flip, "Camera");
        LinearLayout bSet = Ui.iconButton(this, R.drawable.ic_settings, "Settings");
        LinearLayout bHide = Ui.iconButton(this, R.drawable.ic_hide, "Hide");
        bScript.setOnClickListener(v -> openScriptSheet());
        bRestart.setOnClickListener(v -> restart());
        bFlip.setOnClickListener(v -> flipCamera());
        bSet.setOnClickListener(v -> openSettings());
        bHide.setOnClickListener(v -> setHidden(true));

        playBtn = new FrameLayout(this);
        playBtn.setBackground(Ui.goldGradient(dp(30)));
        playBtn.setElevation(dp(6));
        playIcon = new ImageView(this);
        playIcon.setImageTintList(ColorStateList.valueOf(Ui.NAVY2));
        playBtn.addView(playIcon, Ui.frame(dp(30), dp(30), Gravity.CENTER));
        playBtn.setOnClickListener(v -> togglePlay());

        recBtn = new FrameLayout(this);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x33000000);
        ring.setStroke(dp(3), Ui.WHITE);
        recBtn.setBackground(ring);
        recInner = new View(this);
        recInner.setBackground(Ui.round(Ui.RED, dp(22), 0, 0));
        recBtn.addView(recInner, Ui.frame(dp(44), dp(44), Gravity.CENTER));
        recBtn.setOnClickListener(v -> toggleRecord());

        r2.addView(bScript, new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(bRestart, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams big = new LinearLayout.LayoutParams(dp(58), dp(58));
        big.leftMargin = dp(4);
        big.rightMargin = dp(4);
        r2.addView(playBtn, big);
        LinearLayout.LayoutParams big2 = new LinearLayout.LayoutParams(dp(62), dp(62));
        big2.leftMargin = dp(4);
        big2.rightMargin = dp(4);
        r2.addView(recBtn, big2);
        r2.addView(bFlip, new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(bSet, new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(bHide, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(r2);
        bottomWrap.addView(card);
        root.addView(bottomWrap, Ui.frame(-1, -2, Gravity.BOTTOM));

        // ---------- floating show button ----------
        showBtn = new ImageView(this);
        showBtn.setImageResource(R.drawable.ic_show);
        showBtn.setImageTintList(ColorStateList.valueOf(Ui.GOLD));
        showBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
        showBtn.setBackground(Ui.round(0x9907112A, dp(24), Ui.LINE, dp(1)));
        showBtn.setVisibility(View.GONE);
        showBtn.setOnClickListener(v -> setHidden(false));
        FrameLayout.LayoutParams sbl = Ui.frame(dp(46), dp(46), Gravity.TOP | Gravity.END);
        sbl.topMargin = dp(14);
        sbl.rightMargin = dp(14);
        root.addView(showBtn, sbl);

        recLabel = Ui.text(this, "", 13, Ui.WHITE, Ui.brand);
        recLabel.setPadding(dp(12), dp(6), dp(12), dp(6));
        recLabel.setBackground(Ui.round(0xCCE53935, dp(20), 0, 0));
        recLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams rll = Ui.frame(-2, -2, Gravity.TOP | Gravity.START);
        rll.topMargin = dp(80);
        rll.leftMargin = dp(16);
        root.addView(recLabel, rll);

        countText = Ui.text(this, "", 140, Ui.GOLD, Ui.brand);
        countText.setGravity(Gravity.CENTER);
        countText.setShadowLayer(24, 0, 6, 0xCC000000);
        countText.setVisibility(View.GONE);
        root.addView(countText, Ui.frame(-1, -1, Gravity.CENTER));

        sheetHost = new FrameLayout(this);
        sheetHost.setVisibility(View.GONE);
        root.addView(sheetHost, new FrameLayout.LayoutParams(-1, -1));

        root.getViewTreeObserver().addOnGlobalLayoutListener(this::layoutPrompter);
    }

    private int lastRootH = -1, lastPh = -1, lastFocus = -1;

    private void layoutPrompter() {
        int h = root.getHeight();
        if (h <= 0) return;
        if (h == lastRootH && ph == lastPh && focus == lastFocus) return;
        lastRootH = h; lastPh = ph; lastFocus = focus;
        int top = topBar.getHeight() > 0 ? topBar.getHeight() - dp(6) : dp(70);
        int boxH = Math.max(dp(160), h * ph / 100);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, boxH);
        lp.topMargin = top;
        prompterBox.setLayoutParams(lp);
        int fy = boxH * focus / 100;
        FrameLayout.LayoutParams rl = (FrameLayout.LayoutParams) readLine.getLayoutParams();
        rl.topMargin = fy;
        readLine.setLayoutParams(rl);
        tv.setPadding(dp(22), fy, dp(22), boxH);
        main.post(() -> scrollToCur(false));
    }

    private int focusY() {
        return prompterBox.getHeight() * focus / 100;
    }

    private void applyAll() {
        applyText();
        applySpeed();
        applyMode();
        applyLook();
        setScript();
        updatePlayIcon();
    }

    private void applyText() {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, fs);
        tv.setLineSpacing(0, lh);
        main.post(() -> scrollToCur(false));
    }

    private void applySpeed() { speedText.setText(String.valueOf(speed)); }

    private void applyLook() {
        prompterBox.setScaleX(mirror ? -1f : 1f);
        previewView.setVisibility(showCam ? View.VISIBLE : View.INVISIBLE);
        previewView.setScaleType(fill ? PreviewView.ScaleType.FILL_CENTER : PreviewView.ScaleType.FIT_CENTER);
        int a = Math.round(dim * 2.55f);
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(a, 7, 17, 42), Color.argb(a, 7, 17, 42), Color.argb(a / 3, 7, 17, 42), 0});
        prompterBox.setBackground(shade);
        heardBar.setVisibility(showHeard && voiceMode && !hidden ? View.VISIBLE : View.GONE);
        lastRootH = -1;
        layoutPrompter();
    }

    private void applyMode() {
        Ui.stylePill(this, segVoice, voiceMode);
        Ui.stylePill(this, segAuto, !voiceMode);
        speedGroup.setVisibility(voiceMode ? View.GONE : View.VISIBLE);
        heardBar.setVisibility(showHeard && voiceMode && !hidden ? View.VISIBLE : View.GONE);
    }

    private void setScript() {
        tv.setText(script, TextView.BufferType.SPANNABLE);
        tracker.setText(script);
        tracker.cur = Math.min(sp.getInt("pos", 0), tracker.size());
        highlight();
        main.post(() -> scrollToCur(false));
    }

    private void setHidden(boolean h) {
        hidden = h;
        int vis = h ? View.GONE : View.VISIBLE;
        topBar.animate().alpha(h ? 0f : 1f).setDuration(200).withEndAction(() -> topBar.setVisibility(vis)).start();
        if (!h) topBar.setVisibility(View.VISIBLE);
        bottomWrap.setVisibility(vis);
        heardBar.setVisibility(showHeard && voiceMode && !h ? View.VISIBLE : View.GONE);
        showBtn.setVisibility(h ? View.VISIBLE : View.GONE);
        showBtn.setAlpha(0.55f);
        if (recording != null) recLabel.setVisibility(View.VISIBLE);
    }

    /* ======================= reading position ======================= */

    private void highlight() {
        CharSequence t = tv.getText();
        if (!(t instanceof Spannable)) return;
        Spannable s = (Spannable) t;
        s.removeSpan(doneSpan);
        s.removeSpan(curSpan);
        int n = tracker.size();
        if (n == 0) return;
        int c = Math.min(tracker.cur, n);
        if (c > 0) s.setSpan(doneSpan, 0, tracker.words.get(c - 1).end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (c < n) {
            ScriptTracker.Word w = tracker.words.get(c);
            s.setSpan(curSpan, w.start, w.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private void scrollToCur(boolean animate) {
        Layout lay = tv.getLayout();
        if (lay == null || tracker.size() == 0) return;
        int c = Math.min(tracker.cur, tracker.size() - 1);
        int line = lay.getLineForOffset(tracker.words.get(c).start);
        int target = Math.max(0, lay.getLineTop(line) - dp(4));
        if (scrollAnim != null) scrollAnim.cancel();
        if (!animate) { scroll.scrollTo(0, target); return; }
        scrollAnim = ValueAnimator.ofInt(scroll.getScrollY(), target);
        scrollAnim.setDuration(420);
        scrollAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        scrollAnim.addUpdateListener(a -> scroll.scrollTo(0, (int) a.getAnimatedValue()));
        scrollAnim.start();
    }

    /** after the user drags the text, read from the line now under the gold line */
    private void syncFromScroll() {
        if (autoPlaying) return;
        Layout lay = tv.getLayout();
        if (lay == null || tracker.size() == 0) return;
        int y = scroll.getScrollY() + dp(8);
        int line = lay.getLineForVertical(Math.max(0, y));
        int idx = tracker.wordAtOffset(lay.getLineStart(line));
        if (idx != tracker.cur) {
            tracker.cur = idx;
            highlight();
            savePos();
        }
    }

    private void savePos() { sp.edit().putInt("pos", tracker.cur).apply(); }

    private void restart() {
        tracker.cur = 0;
        highlight();
        scrollToCur(true);
        savePos();
        heardText.setText("—");
    }

    @Override
    public void onHeard(String text, boolean fin) {
        if (showHeard) {
            String[] p = text.trim().split("\\s+");
            int from = Math.max(0, p.length - 7);
            StringBuilder b = new StringBuilder();
            for (int i = from; i < p.length; i++) { if (b.length() > 0) b.append(' '); b.append(p[i]); }
            heardText.setText(b.toString());
            heardText.setTextColor(Ui.WHITE);
        }
        if (!voiceMode) return;
        if (tracker.onHeard(text)) {
            highlight();
            scrollToCur(true);
            savePos();
        }
    }

    @Override
    public void onState(String state, boolean live, boolean error) {
        if (recording != null) return; // chip shows REC while recording
        statusText.setText(state);
        int c = error ? Ui.RED : (live ? 0xFF2ECC71 : Ui.GOLD);
        statusDot.setBackground(Ui.round(c, dp(6), 0, 0));
    }

    /* ======================= modes ======================= */

    private void setMode(boolean v) {
        if (voiceMode == v) return;
        voiceMode = v;
        save();
        stopAuto();
        if (v) { startVoice(); } else { voice.stop(); voiceWanted = false; onState("Auto scroll", false, false); }
        applyMode();
        updatePlayIcon();
    }

    private void togglePlay() {
        if (voiceMode) {
            if (voice.isOn()) { voice.stop(); voiceWanted = false; }
            else startVoice();
        } else {
            if (autoPlaying) stopAuto(); else startAuto();
        }
        updatePlayIcon();
    }

    private void updatePlayIcon() {
        boolean on = voiceMode ? voice.isOn() : autoPlaying;
        if (voiceMode) playIcon.setImageResource(on ? R.drawable.ic_mic : R.drawable.ic_mic_off);
        else playIcon.setImageResource(on ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPerms();
            return;
        }
        voiceWanted = true;
        voice.setLang(lang);
        voice.start();
        updatePlayIcon();
    }

    private final Choreographer.FrameCallback autoFrame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            if (!autoPlaying) return;
            if (lastFrame != 0) {
                float dt = (now - lastFrame) / 1e9f;
                autoAcc += speed * dp(1) * 0.6f * dt;
                int px = (int) autoAcc;
                if (px > 0) {
                    autoAcc -= px;
                    scroll.scrollBy(0, px);
                    Layout lay = tv.getLayout();
                    if (lay != null && tracker.size() > 0) {
                        int line = lay.getLineForVertical(scroll.getScrollY() + dp(8));
                        int idx = tracker.wordAtOffset(lay.getLineStart(line));
                        if (idx != tracker.cur) { tracker.cur = idx; highlight(); }
                    }
                }
            }
            lastFrame = now;
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void startAuto() {
        autoPlaying = true;
        lastFrame = 0;
        autoAcc = 0;
        Choreographer.getInstance().postFrameCallback(autoFrame);
        onState("Auto scroll", true, false);
    }

    private void stopAuto() {
        if (!autoPlaying) return;
        autoPlaying = false;
        Choreographer.getInstance().removeFrameCallback(autoFrame);
        savePos();
        onState("Paused", false, false);
        updatePlayIcon();
    }

    /* ======================= camera ======================= */

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(this);
        f.addListener(() -> {
            try {
                provider = f.get();
                bindCamera();
            } catch (Exception e) {
                toast("Camera could not start");
            }
        }, exec);
    }

    private Quality quality() {
        if ("720".equals(res)) return Quality.HD;
        if ("2160".equals(res)) return Quality.UHD;
        return Quality.FHD;
    }

    private void bindCamera() {
        if (provider == null) return;
        try {
            provider.unbindAll();
            Preview preview = new Preview.Builder().build();
            preview.setSurfaceProvider(previewView.getSurfaceProvider());
            Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality(), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build();
            videoCapture = VideoCapture.withOutput(recorder);
            CameraSelector sel = front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
            if (!provider.hasCamera(sel)) {
                front = !front;
                sel = front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
            }
            provider.bindToLifecycle(this, sel, preview, videoCapture);
        } catch (Exception e) {
            toast("Camera error: " + e.getMessage());
        }
    }

    private void flipCamera() {
        if (recording != null) { toast("Stop recording to switch camera"); return; }
        front = !front;
        save();
        bindCamera();
        toast(front ? "Front camera" : "Back camera");
    }

    private void toggleRecord() {
        if (recording != null) { stopRecord(); return; }
        if (recStarting) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { askPerms(); return; }
        if (videoCapture == null) { toast("Camera not ready"); return; }
        recStarting = true;
        countdown(cd, this::startRecord);
    }

    private void countdown(int n, Runnable done) {
        if (n <= 0) { countText.setVisibility(View.GONE); done.run(); return; }
        countText.setVisibility(View.VISIBLE);
        countText.setText(String.valueOf(n));
        countText.setScaleX(1.3f);
        countText.setScaleY(1.3f);
        countText.setAlpha(1f);
        countText.animate().scaleX(1f).scaleY(1f).alpha(0.6f).setDuration(900).start();
        main.postDelayed(() -> countdown(n - 1, done), 1000);
    }

    private void startRecord() {
        recStarting = false;
        if (videoCapture == null) return;
        lastName = "ChaturTrader_" + new SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, lastName);
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        if (Build.VERSION.SDK_INT >= 29) cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ChaturTrader");
        MediaStoreOutputOptions opts = new MediaStoreOutputOptions.Builder(getContentResolver(),
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(cv).build();
        try {
            PendingRecording pr = videoCapture.getOutput().prepareRecording(this, opts);
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                pr = pr.withAudioEnabled();
            }
            recSecs = 0;
            recording = pr.start(exec, this::onRecEvent);
        } catch (Exception e) {
            recording = null;
            toast("Recording failed: " + e.getMessage());
            return;
        }
        recInner.animate().scaleX(0.6f).scaleY(0.6f).setDuration(200).start();
        recInner.setBackground(Ui.round(Ui.RED, dp(8), 0, 0));
        recLabel.setText("● REC 00:00");
        recLabel.setVisibility(View.VISIBLE);
        statusText.setText("Recording");
        statusDot.setBackground(Ui.round(Ui.RED, dp(6), 0, 0));
        if (!voiceMode && !autoPlaying) startAuto();
        updatePlayIcon();
    }

    private void onRecEvent(VideoRecordEvent ev) {
        if (ev instanceof VideoRecordEvent.Status) {
            long s = ev.getRecordingStats().getRecordedDurationNanos() / 1_000_000_000L;
            if (s != recSecs) {
                recSecs = s;
                recLabel.setText(String.format(Locale.US, "● REC %02d:%02d", s / 60, s % 60));
            }
        } else if (ev instanceof VideoRecordEvent.Finalize) {
            VideoRecordEvent.Finalize fz = (VideoRecordEvent.Finalize) ev;
            recording = null;
            recInner.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
            recInner.setBackground(Ui.round(Ui.RED, dp(22), 0, 0));
            recLabel.setVisibility(View.GONE);
            Uri u = fz.getOutputResults().getOutputUri();
            boolean saved = u != null && !Uri.EMPTY.equals(u);
            onState(voiceMode ? (voice.isOn() ? "Listening" : "Voice off") : "Paused", voiceMode && voice.isOn(), false);
            if (saved) {
                lastVideo = u;
                openDoneSheet(fz.hasError() ? fz.getError() : 0);
            } else {
                toast("Recording not saved (error " + fz.getError() + ")");
            }
        }
    }

    private void stopRecord() {
        if (recording != null) {
            recording.stop();
        }
        if (!voiceMode) stopAuto();
    }

    /* ======================= sheets ======================= */

    private LinearLayout openSheet(String title) {
        sheetHost.removeAllViews();
        sheetHost.setBackgroundColor(0x99000000);
        sheetHost.setVisibility(View.VISIBLE);
        sheetHost.setOnClickListener(v -> closeSheet());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(0xFA0B1733, dp(28), 0x66F2C14E, dp(1)));
        card.setPadding(dp(20), dp(16), dp(20), dp(20));
        card.setClickable(true);

        View handle = new View(this);
        handle.setBackground(Ui.round(0x55FFFFFF, dp(3), 0, 0));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(44), dp(5));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = dp(12);
        card.addView(handle, hl);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.text(this, title, 20, Ui.WHITE, Ui.brand);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView x = Ui.icon(this, R.drawable.ic_close, Ui.MUTED, 34);
        x.setPadding(dp(6), dp(6), dp(6), dp(6));
        x.setBackground(Ui.round(0x1AFFFFFF, dp(17), 0, 0));
        x.setOnClickListener(v -> closeSheet());
        head.addView(x);
        card.addView(head);
        View gl = new View(this);
        gl.setBackground(Ui.goldGradient(dp(1)));
        LinearLayout.LayoutParams gll = new LinearLayout.LayoutParams(dp(48), dp(3));
        gll.topMargin = dp(8);
        gll.bottomMargin = dp(14);
        card.addView(gl, gll);

        FrameLayout.LayoutParams lp = Ui.frame(-1, -2, Gravity.BOTTOM);
        lp.leftMargin = dp(8);
        lp.rightMargin = dp(8);
        lp.bottomMargin = dp(8);
        sheetHost.addView(card, lp);
        card.setTranslationY(dp(60));
        card.setAlpha(0f);
        card.animate().translationY(0).alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
        return card;
    }

    private void closeSheet() {
        sheetHost.setVisibility(View.GONE);
        sheetHost.removeAllViews();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    private boolean sheetOpen() { return sheetHost.getVisibility() == View.VISIBLE; }

    private TextView actionButton(String label, boolean primary) {
        TextView b = Ui.text(this, label, 14, primary ? Ui.NAVY2 : Ui.WHITE, Ui.brand);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), dp(14), dp(10), dp(14));
        Ui.ripple(b, primary ? Ui.goldGradient(dp(16)) : Ui.round(0x1AFFFFFF, dp(16), Ui.LINE, dp(1)));
        b.setClickable(true);
        return b;
    }

    private EditText scriptEdit;

    private void openScriptSheet() {
        LinearLayout card = openSheet("Your Script");
        scriptEdit = new EditText(this);
        scriptEdit.setText(script);
        scriptEdit.setTextColor(Ui.WHITE);
        scriptEdit.setHintTextColor(0x66FFFFFF);
        scriptEdit.setHint("Paste or type your script here…");
        scriptEdit.setTypeface(Ui.deva);
        scriptEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        scriptEdit.setGravity(Gravity.TOP | Gravity.START);
        scriptEdit.setBackground(Ui.round(0x33000000, dp(16), Ui.LINE, dp(1)));
        scriptEdit.setPadding(dp(14), dp(12), dp(14), dp(12));
        scriptEdit.setLineSpacing(0, 1.25f);
        int h = Math.max(dp(220), root.getHeight() * 45 / 100);
        card.addView(scriptEdit, new LinearLayout.LayoutParams(-1, h));

        TextView info = Ui.text(this, words(script) + " words", 12, Ui.MUTED, Ui.brandBold);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-2, -2);
        il.topMargin = dp(8);
        card.addView(info, il);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(12), 0, 0);
        TextView paste = actionButton("Paste", false);
        TextView clear = actionButton("Clear", false);
        TextView file = actionButton("Open file", false);
        TextView use = actionButton("Save", true);
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = cm == null ? null : cm.getPrimaryClip();
            if (cd != null && cd.getItemCount() > 0) {
                CharSequence t = cd.getItemAt(0).coerceToText(this);
                if (t != null) scriptEdit.setText(t);
            } else toast("Clipboard is empty");
        });
        clear.setOnClickListener(v -> scriptEdit.setText(""));
        file.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/*");
            try { startActivityForResult(i, REQ_OPEN_TXT); } catch (Exception e) { toast("No file app found"); }
        });
        use.setOnClickListener(v -> {
            script = scriptEdit.getText().toString();
            sp.edit().putString("script", script).putInt("pos", 0).apply();
            setScript();
            closeSheet();
            toast("Script saved");
        });
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(0, -2, 1);
        w.rightMargin = dp(8);
        row.addView(paste, w);
        row.addView(clear, new LinearLayout.LayoutParams(w));
        row.addView(file, new LinearLayout.LayoutParams(w));
        row.addView(use, new LinearLayout.LayoutParams(0, -2, 1.2f));
        card.addView(row);
    }

    private static int words(String s) {
        String t = s.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_OPEN_TXT || result != RESULT_OK || data == null || data.getData() == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData());
             BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            StringBuilder b = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) b.append(line).append('\n');
            if (scriptEdit != null) scriptEdit.setText(b.toString().trim());
        } catch (Exception e) {
            toast("Could not read file");
        }
    }

    // ---------- settings sheet ----------

    private interface IntCb { void on(int v); }
    private interface BoolCb { void on(boolean v); }

    private void addSection(LinearLayout box, String title) {
        TextView t = Ui.text(this, title, 11, Ui.GOLD, Ui.brand);
        t.setLetterSpacing(0.14f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(6);
        box.addView(t, lp);
    }

    private void addSlider(LinearLayout box, String label, int min, int max, int value, String unit, IntCb cb) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        LinearLayout top = new LinearLayout(this);
        TextView l = Ui.text(this, label, 15, Ui.WHITE, Ui.brandBold);
        top.addView(l, new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = Ui.text(this, value + unit, 15, Ui.GOLD, Ui.brand);
        top.addView(val);
        r.addView(top);
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(value - min);
        s.setProgressTintList(ColorStateList.valueOf(Ui.GOLD));
        s.setThumbTintList(ColorStateList.valueOf(Ui.GOLD));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean u) { val.setText((p + min) + unit); if (u) cb.on(p + min); }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { save(); }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(4);
        r.addView(s, sl);
        box.addView(r);
    }

    private void addToggle(LinearLayout box, String label, String sub, boolean value, BoolCb cb) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(8), 0, dp(8));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Ui.text(this, label, 15, Ui.WHITE, Ui.brandBold));
        if (sub != null) {
            TextView s = Ui.text(this, sub, 12, Ui.MUTED, null);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
            sl.topMargin = dp(3);
            txt.addView(s, sl);
        }
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(this);
        sw.setChecked(value);
        int[][] st = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(st, new int[]{Ui.GOLD, 0xFFB0B8C8}));
        sw.setTrackTintList(new ColorStateList(st, new int[]{0x88F2C14E, 0x44FFFFFF}));
        sw.setOnCheckedChangeListener((b, c) -> { cb.on(c); save(); });
        r.addView(sw);
        box.addView(r);
    }

    private void addChoice(LinearLayout box, String label, String[] labels, String[] values, String cur, java.util.function.Consumer<String> cb) {
        TextView l = Ui.text(this, label, 15, Ui.WHITE, Ui.brandBold);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.topMargin = dp(8);
        box.addView(l, ll);
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(8), 0, dp(6));
        TextView[] pills = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            pills[i] = Ui.pill(this, labels[i], values[i].equals(cur));
            pills[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            pills[i].setOnClickListener(v -> {
                for (int j = 0; j < pills.length; j++) Ui.stylePill(this, pills[j], j == k);
                cb.accept(values[k]);
                save();
            });
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
            pl.rightMargin = dp(8);
            r.addView(pills[i], pl);
        }
        box.addView(r);
    }

    private void openSettings() {
        LinearLayout card = openSheet("Settings");
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        sv.addView(box);
        card.addView(sv, new LinearLayout.LayoutParams(-1, Math.max(dp(300), root.getHeight() * 62 / 100)));

        addSection(box, "TEXT");
        addSlider(box, "Text size", 18, 80, fs, "", v -> { fs = v; applyText(); });
        addSlider(box, "Line spacing", 100, 200, Math.round(lh * 100), "%", v -> { lh = v / 100f; applyText(); });
        addSlider(box, "Text area height", 25, 75, ph, "%", v -> { ph = v; layoutPrompter(); });
        addSlider(box, "Reading line position", 8, 50, focus, "%", v -> { focus = v; layoutPrompter(); });
        addToggle(box, "Mirror text", "For teleprompter glass", mirror, v -> { mirror = v; applyLook(); });

        addSection(box, "VOICE");
        addChoice(box, "Voice language", new String[]{"Hindi", "Marathi", "English (India)"},
                new String[]{"hi-IN", "mr-IN", "en-IN"}, lang, v -> { lang = v; if (voice.isOn()) voice.setLang(v); });
        addToggle(box, "Show heard words", "See what the phone is hearing", showHeard, v -> { showHeard = v; applyLook(); });

        addSection(box, "CAMERA & RECORDING");
        addToggle(box, "Show camera", null, showCam, v -> { showCam = v; applyLook(); });
        addToggle(box, "Fill screen with camera", "Off = full camera view, no crop", fill, v -> { fill = v; applyLook(); });
        addSlider(box, "Background shade behind text", 0, 90, dim, "%", v -> { dim = v; applyLook(); });
        addChoice(box, "Video quality", new String[]{"720p", "1080p", "4K"}, new String[]{"720", "1080", "2160"}, res,
                v -> { res = v; if (recording == null) bindCamera(); });
        addChoice(box, "Countdown before recording", new String[]{"Off", "3 sec", "5 sec"}, new String[]{"0", "3", "5"},
                String.valueOf(cd), v -> cd = Integer.parseInt(v));
        addSlider(box, "Auto scroll speed", 5, 200, speed, "", v -> { speed = v; applySpeed(); });

        TextView foot = Ui.text(this, "Videos are saved in Gallery → Movies / ChaturTrader\nLEARN THE SKILL. BUILD THE MINDSET. MASTER THE EXECUTION.", 11, Ui.MUTED, Ui.brandBold);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(20);
        box.addView(foot, fl);
    }

    private void openDoneSheet(int error) {
        LinearLayout card = openSheet("Video Saved");
        TextView where = Ui.text(this, "Gallery → Movies / ChaturTrader", 15, Ui.GOLD, Ui.brand);
        card.addView(where);
        TextView name = Ui.text(this, lastName + String.format(Locale.US, "  ·  %02d:%02d", recSecs / 60, recSecs % 60), 13, Ui.MUTED, Ui.brandBold);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.topMargin = dp(8);
        card.addView(name, nl);
        if (error != 0) {
            TextView w = Ui.text(this, "Recording ended early (code " + error + ")", 12, 0xFFFF8A80, Ui.brandBold);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
            wl.topMargin = dp(6);
            card.addView(w, wl);
        }
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(18), 0, 0);
        TextView play = actionButton("Play", true);
        TextView share = actionButton("Share", false);
        TextView del = actionButton("Delete", false);
        play.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(lastVideo, "video/mp4");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(i);
            } catch (Exception e) { toast("No video player found"); }
        });
        share.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("video/mp4");
                i.putExtra(Intent.EXTRA_STREAM, lastVideo);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Share video"));
            } catch (Exception e) { toast("Could not share"); }
        });
        del.setOnClickListener(v -> {
            try { getContentResolver().delete(lastVideo, null, null); toast("Deleted"); }
            catch (Exception e) { toast("Delete it from Gallery"); }
            closeSheet();
        });
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(0, -2, 1);
        w.rightMargin = dp(8);
        row.addView(play, w);
        row.addView(share, new LinearLayout.LayoutParams(w));
        row.addView(del, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(row);
    }

    /* ======================= permissions & lifecycle ======================= */

    private boolean needPerms() {
        return checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
    }

    private boolean askedOnce = false;

    private void askPerms() {
        boolean blocked = askedOnce
                && (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO));
        if (blocked) { openPermSheet(); return; }
        askedOnce = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERMS);
    }

    private void openPermSheet() {
        LinearLayout card = openSheet("Allow Camera & Mic");
        TextView t = Ui.text(this, "Open Settings → Permissions → allow Camera and Microphone, then come back.", 14, Ui.WHITE, Ui.brandBold);
        t.setLineSpacing(dp(4), 1f);
        card.addView(t);
        TextView b = actionButton("Open Settings", true);
        b.setOnClickListener(v -> {
            closeSheet();
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            } catch (Exception ignored) { }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = dp(18);
        card.addView(b, bl);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        super.onRequestPermissionsResult(req, p, g);
        if (req != REQ_PERMS) return;
        askedOnce = true;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        else toast("Camera permission needed");
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            if (voiceMode) startVoice();
        } else toast("Microphone permission needed for voice scroll");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (provider == null && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        if (voiceMode && voiceWanted && !voice.isOn()
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            voice.start();
        }
        updatePlayIcon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        boolean was = voiceWanted;
        voice.stop();
        voiceWanted = was;
        stopAuto();
        savePos();
    }

    @Override
    protected void onDestroy() {
        voice.destroy();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (sheetOpen()) { closeSheet(); return; }
        if (hidden) { setHidden(false); return; }
        if (recording != null) { toast("Stop recording first"); return; }
        super.onBackPressed();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
