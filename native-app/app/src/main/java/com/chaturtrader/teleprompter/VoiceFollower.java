package com.chaturtrader.teleprompter;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/** Keeps Google speech recognition running continuously and reports what it hears. */
public class VoiceFollower {

    public interface Listener {
        void onHeard(String text, boolean fin);
        void onState(String state, boolean live, boolean error);
    }

    private final Context ctx;
    private final Listener l;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer rec;
    private AudioManager audio;
    private boolean want = false, running = false, muted = false;
    private int errors = 0;
    private String lang = "hi-IN";

    public VoiceFollower(Context c, Listener listener) {
        ctx = c;
        l = listener;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
    }

    public boolean isOn() { return want; }

    public void setLang(String lang) {
        this.lang = lang;
        if (want) { stopInternal(); h.postDelayed(this::startInternal, 250); }
    }

    public void start() {
        if (want) return;
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            l.onState("Google voice not found", false, true);
            return;
        }
        want = true;
        errors = 0;
        startInternal();
    }

    public void stop() {
        want = false;
        h.removeCallbacksAndMessages(null);
        stopInternal();
        setMuted(false);
        l.onState("Voice off", false, false);
    }

    public void destroy() {
        stop();
        if (rec != null) { try { rec.destroy(); } catch (Exception ignored) { } rec = null; }
    }

    private void stopInternal() {
        running = false;
        if (rec != null) { try { rec.cancel(); } catch (Exception ignored) { } }
    }

    private void recreate() {
        if (rec != null) { try { rec.destroy(); } catch (Exception ignored) { } }
        rec = SpeechRecognizer.createSpeechRecognizer(ctx);
        rec.setRecognitionListener(listener);
    }

    private void startInternal() {
        if (!want) return;
        if (rec == null) recreate();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        i.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L);
        if (Build.VERSION.SDK_INT >= 33) {
            i.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
        }
        setMuted(true);
        try {
            running = true;
            rec.startListening(i);
        } catch (Exception e) {
            running = false;
            retry(600, "Voice restarting…", true);
        }
    }

    private void retry(long ms, String msg, boolean fresh) {
        if (!want) return;
        if (msg != null) l.onState(msg, false, errors > 3);
        h.removeCallbacksAndMessages(null);
        h.postDelayed(() -> {
            if (!want) return;
            if (fresh) recreate();
            startInternal();
        }, ms);
    }

    /** Hide the start/stop beeps of the recogniser. */
    private void setMuted(boolean m) {
        if (muted == m || audio == null) return;
        int dir = m ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
        int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM};
        for (int st : streams) {
            try { audio.adjustStreamVolume(st, dir, 0); } catch (Exception ignored) { }
        }
        muted = m;
    }

    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (r == null || r.isEmpty() || r.get(0) == null) ? "" : r.get(0);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle params) { l.onState("Listening", true, false); }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float rmsdB) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { }
        @Override public void onEvent(int eventType, Bundle params) { }

        @Override public void onPartialResults(Bundle b) {
            String t = first(b);
            if (!t.isEmpty()) { errors = 0; l.onHeard(t, false); }
        }

        @Override public void onResults(Bundle b) {
            running = false;
            String t = first(b);
            if (!t.isEmpty()) { errors = 0; l.onHeard(t, true); }
            if (want) h.post(VoiceFollower.this::startInternal);
        }

        @Override public void onError(int error) {
            running = false;
            if (!want) return;
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    retry(80, null, false);
                    return;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    want = false;
                    setMuted(false);
                    l.onState("Allow microphone", false, true);
                    return;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                    errors++;
                    retry(1500, "No internet – retrying", true);
                    return;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    errors++;
                    retry(500, "Voice restarting…", true);
                    return;
                case SpeechRecognizer.ERROR_AUDIO:
                    errors++;
                    retry(800, "Mic busy – retrying", true);
                    return;
                case 12: // ERROR_LANGUAGE_NOT_SUPPORTED
                case 13: // ERROR_LANGUAGE_UNAVAILABLE
                    errors++;
                    retry(2500, "Hindi voice not available on phone", true);
                    return;
                default:
                    errors++;
                    retry(errors > 5 ? 2000 : 400, errors > 3 ? "Voice error " + error + " – retrying" : null, true);
            }
        }
    };
}
