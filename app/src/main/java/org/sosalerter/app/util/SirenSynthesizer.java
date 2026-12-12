package org.sosalerter.app.util;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mesin sintesis dering darurat SOS jernih, lantang, dan bebas bentrok audio (44.1 kHz, 16-bit PCM):
 * - Meminta AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE otomatis agar musik/video/notifikasi lain dijeda sementara.
 * - Meredam sirine secara otomatis (auto-mute halus) apabila perangkat sedang berdering panggilan telepon
 *   (MODE_RINGTONE) atau sedang dalam percakapan telepon/VoIP (MODE_IN_CALL / MODE_IN_COMMUNICATION)
 *   sehingga tidak pernah bentrok dengan nada dering telepon maupun suara panggilan darurat.
 */
public final class SirenSynthesizer {

    public static final int TYPE_CLASSIC_ORIGINAL = 0;
    public static final int TYPE_FAST_RESCUE_YELP = 1;
    public static final int TYPE_MORSE_SOS_BEACON = 2;
    public static final int TYPE_AMBULANCE_HILO = 3;
    public static final int TYPE_SYSTEM_ALARM = 4;

    // Alias kompatibilitas
    public static final int TYPE_POLICE_STORM = TYPE_CLASSIC_ORIGINAL;

    public interface RunCondition {
        boolean shouldKeepPlaying();
    }

    public interface AudioTrackHolder {
        boolean onTrackCreated(AudioTrack track);
        void onTrackFinished(AudioTrack track);
    }

    private static final Object PREVIEW_LOCK = new Object();
    private static final AtomicInteger PREVIEW_GEN = new AtomicInteger(0);
    private static volatile Thread previewThread;
    private static volatile AudioTrack previewTrack;
    private static volatile MediaPlayer previewMediaPlayer;

    private SirenSynthesizer() {}

    /**
     * Memeriksa apakah perangkat sedang berdering panggilan masuk atau sedang dalam panggilan telepon/WA
     * (menggunakan AudioManager publik tanpa memerlukan izin READ_PHONE_STATE).
     */
    public static boolean isCallOrRingtoneActive(AudioManager am) {
        if (am == null) return false;
        try {
            int mode = am.getMode();
            return mode == AudioManager.MODE_RINGTONE
                    || mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION
                    || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            && mode == AudioManager.MODE_CALL_SCREENING);
        } catch (Exception e) {
            return false;
        }
    }

    private static final class ExclusiveFocusHandle {
        final AudioManager audioManager;
        final AudioFocusRequest focusRequestOreo;
        final AudioManager.OnAudioFocusChangeListener legacyListener;

        ExclusiveFocusHandle(AudioManager am, AudioFocusRequest req, AudioManager.OnAudioFocusChangeListener listener) {
            this.audioManager = am;
            this.focusRequestOreo = req;
            this.legacyListener = listener;
        }

        void release() {
            if (audioManager == null) return;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequestOreo != null) {
                    audioManager.abandonAudioFocusRequest(focusRequestOreo);
                } else if (legacyListener != null) {
                    //noinspection deprecation
                    audioManager.abandonAudioFocus(legacyListener);
                }
            } catch (Exception ignored) {}
        }
    }

    private static ExclusiveFocusHandle acquireExclusiveAlarmFocus(Context context) {
        if (context == null) return new ExclusiveFocusHandle(null, null, null);
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return new ExclusiveFocusHandle(null, null, null);

            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();

            AudioManager.OnAudioFocusChangeListener noopListener = focusChange -> {};

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(attrs)
                        .setAcceptsDelayedFocusGain(false)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(noopListener)
                        .build();
                am.requestAudioFocus(req);
                return new ExclusiveFocusHandle(am, req, noopListener);
            } else {
                //noinspection deprecation
                am.requestAudioFocus(noopListener, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE);
                return new ExclusiveFocusHandle(am, null, noopListener);
            }
        } catch (Exception e) {
            return new ExclusiveFocusHandle(null, null, null);
        }
    }

    private static double smoothGate(double pos, double dur, double rampSec) {
        if (pos <= 0.0 || pos >= dur) return 0.0;
        if (pos < rampSec) {
            return 0.5 - 0.5 * Math.cos(Math.PI * (pos / rampSec));
        }
        if (pos > dur - rampSec) {
            return 0.5 - 0.5 * Math.cos(Math.PI * ((dur - pos) / rampSec));
        }
        return 1.0;
    }

    public static boolean playBlockingLoop(Context context, int sirenType, RunCondition condition,
                                           AudioTrackHolder holder) {
        return playBlockingLoopInternal(context, sirenType, condition, holder, false);
    }

    private static boolean playBlockingLoopInternal(Context context, int sirenType, RunCondition condition,
                                                    AudioTrackHolder holder, boolean isPreview) {
        ExclusiveFocusHandle focusHandle = acquireExclusiveAlarmFocus(context);
        try {
            if (sirenType == TYPE_SYSTEM_ALARM && context != null) {
                if (playSystemAlarmLoop(context, condition, isPreview)) {
                    return true;
                }
                sirenType = TYPE_CLASSIC_ORIGINAL;
            }
            AudioManager am = context != null
                    ? (AudioManager) context.getSystemService(Context.AUDIO_SERVICE) : null;
            return playPcmLoopWithCallGuard(am, sirenType, condition, holder);
        } finally {
            focusHandle.release();
        }
    }

    private static boolean playSystemAlarmLoop(Context context, RunCondition condition, boolean isPreview) {
        MediaPlayer mp = null;
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) {
                uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            }
            if (uri == null) return false;

            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(context.getApplicationContext(), uri);
            mp.setLooping(true);
            mp.prepare();

            if (isPreview) {
                synchronized (PREVIEW_LOCK) {
                    previewMediaPlayer = mp;
                }
            }

            if (!isCallOrRingtoneActive(am)) {
                mp.start();
            }

            boolean mutedForCall = false;
            while (condition.shouldKeepPlaying()) {
                boolean callActive = isCallOrRingtoneActive(am);
                if (callActive && !mutedForCall) {
                    mutedForCall = true;
                    try { mp.setVolume(0f, 0f); } catch (Exception ignored) {}
                } else if (!callActive && mutedForCall) {
                    mutedForCall = false;
                    try {
                        mp.setVolume(1f, 1f);
                        if (!mp.isPlaying()) mp.start();
                    } catch (Exception ignored) {}
                }
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (isPreview) {
                synchronized (PREVIEW_LOCK) {
                    if (previewMediaPlayer == mp) {
                        previewMediaPlayer = null;
                    }
                }
            }
            if (mp != null) {
                try {
                    if (mp.isPlaying()) mp.stop();
                } catch (Exception ignored) {}
                try {
                    mp.release();
                } catch (Exception ignored) {}
            }
        }
    }

    public static boolean playBlockingLoop(int sirenType, RunCondition condition,
                                           AudioTrackHolder holder) {
        return playPcmLoopWithCallGuard(null, sirenType, condition, holder);
    }

    private static boolean playPcmLoopWithCallGuard(AudioManager am, int sirenType, RunCondition condition,
                                                    AudioTrackHolder holder) {
        final int sampleRate = 44100;
        final int minBufBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (minBufBytes <= 0) return false;

        AudioTrack track = null;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();

            int bufferBytes = Math.max(minBufBytes, (sampleRate / 6) * 2);
            track = new AudioTrack(
                    attrs,
                    format,
                    bufferBytes,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
            );
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return false;
            }

            if (holder != null && !holder.onTrackCreated(track)) {
                track.release();
                return true;
            }

            track.play();

            final int chunkSamples = 1024;
            final short[] buffer = new short[chunkSamples];
            final double twoPi = 2.0 * Math.PI;
            final double peakAmp = 31600.0;

            double phase = 0.0;
            double currentFreq = 720.0;
            double callDuckGain = 1.0;
            long sampleIndex = 0;

            final double[] sosStarts = {0.00, 0.21, 0.42,   0.72, 1.16, 1.60,   2.04, 2.25, 2.46};
            final double[] sosDurs   = {0.13, 0.13, 0.13,   0.34, 0.34, 0.34,   0.13, 0.13, 0.13};

            while (condition.shouldKeepPlaying()) {
                // Cek tiap ~23ms apakah sedang ada dering telepon masuk atau panggilan berlangsung
                boolean phoneRingOrCallActive = isCallOrRingtoneActive(am);
                double targetCallGain = phoneRingOrCallActive ? 0.0 : 1.0;

                for (int i = 0; i < chunkSamples; i++) {
                    // Transisi amplop halus bebas bunyi klik saat meredam/memulihkan sirine ketika ada panggilan
                    callDuckGain += (targetCallGain - callDuckGain) * 0.006;

                    double t = sampleIndex / (double) sampleRate;
                    double sig;

                    if (sirenType == TYPE_FAST_RESCUE_YELP) {
                        double lfo = 0.5 - 0.5 * Math.cos(twoPi * 2.85 * t);
                        double freq = 720.0 + (820.0 * lfo);
                        phase += twoPi * freq / sampleRate;
                        if (phase >= twoPi) phase -= twoPi;
                        sig = 0.84 * Math.sin(phase) + 0.16 * Math.sin(2.0 * phase);

                    } else if (sirenType == TYPE_MORSE_SOS_BEACON) {
                        double cycle = t % 2.88;
                        double gate = 0.0;
                        for (int k = 0; k < sosStarts.length; k++) {
                            double local = cycle - sosStarts[k];
                            if (local >= 0.0 && local < sosDurs[k]) {
                                gate = smoothGate(local, sosDurs[k], 0.012);
                                break;
                            }
                        }
                        double freq = 1080.0;
                        phase += twoPi * freq / sampleRate;
                        if (phase >= twoPi) phase -= twoPi;
                        sig = (0.80 * Math.sin(phase) + 0.20 * Math.sin(2.0 * phase)) * gate;

                    } else if (sirenType == TYPE_AMBULANCE_HILO) {
                        boolean highNote = ((int) (t / 0.44) % 2) == 0;
                        double targetFreq = highNote ? 960.0 : 720.0;
                        currentFreq += (targetFreq - currentFreq) * 0.0045;
                        phase += twoPi * currentFreq / sampleRate;
                        if (phase >= twoPi) phase -= twoPi;
                        sig = 0.82 * Math.sin(phase) + 0.18 * Math.sin(2.0 * phase);

                    } else {
                        double lfo = 0.5 - 0.5 * Math.cos(twoPi * 0.85 * t);
                        double freq = 680.0 + (600.0 * lfo);
                        phase += twoPi * freq / sampleRate;
                        if (phase >= twoPi) phase -= twoPi;
                        sig = 0.88 * Math.sin(phase) + 0.12 * Math.sin(2.0 * phase);
                    }

                    double masterEnv = sampleIndex < 1540 ? (sampleIndex / 1540.0) : 1.0;
                    buffer[i] = (short) (sig * peakAmp * masterEnv * callDuckGain);
                    sampleIndex++;
                }

                int written = track.write(buffer, 0, chunkSamples);
                if (written < 0) {
                    break;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (holder != null) {
                holder.onTrackFinished(track);
            }
            if (track != null) {
                try {
                    track.pause();
                    track.flush();
                    track.stop();
                } catch (Exception ignored) {}
                try {
                    track.release();
                } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Memutar contoh suara sirine selama 3.0 detik di menu Pengaturan.
     */
    public static void startPreview(Context context, int sirenType, Runnable onFinishedUi) {
        stopPreview();
        if (context == null) return;

        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                int cur = am.getStreamVolume(AudioManager.STREAM_ALARM);
                int minPreview = Math.max(1, (int) Math.round(max * 0.75));
                if (cur < minPreview) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, minPreview, 0);
                }
            }
        } catch (Exception ignored) {}

        final int myGen = PREVIEW_GEN.incrementAndGet();
        final long stopAtMs = System.currentTimeMillis() + 3000L;
        final Context appCtx = context.getApplicationContext();

        Thread t = new Thread(() -> {
            playBlockingLoopInternal(
                    appCtx,
                    sirenType,
                    () -> PREVIEW_GEN.get() == myGen && System.currentTimeMillis() < stopAtMs,
                    new AudioTrackHolder() {
                        @Override
                        public boolean onTrackCreated(AudioTrack track) {
                            synchronized (PREVIEW_LOCK) {
                                if (PREVIEW_GEN.get() != myGen) return false;
                                previewTrack = track;
                                return true;
                            }
                        }

                        @Override
                        public void onTrackFinished(AudioTrack track) {
                            synchronized (PREVIEW_LOCK) {
                                if (previewTrack == track) {
                                    previewTrack = null;
                                }
                            }
                        }
                    },
                    true
            );
            if (PREVIEW_GEN.get() == myGen && onFinishedUi != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onFinishedUi);
            }
        }, "SiwarnaSirenPreview");
        previewThread = t;
        t.start();
    }

    public static boolean isPreviewPlaying() {
        Thread t = previewThread;
        return t != null && t.isAlive();
    }

    public static void stopPreview() {
        PREVIEW_GEN.incrementAndGet();
        synchronized (PREVIEW_LOCK) {
            if (previewTrack != null) {
                try {
                    previewTrack.pause();
                    previewTrack.flush();
                    previewTrack.stop();
                } catch (Exception ignored) {}
                try {
                    previewTrack.release();
                } catch (Exception ignored) {}
                previewTrack = null;
            }
            if (previewMediaPlayer != null) {
                try {
                    if (previewMediaPlayer.isPlaying()) previewMediaPlayer.stop();
                } catch (Exception ignored) {}
                try {
                    previewMediaPlayer.release();
                } catch (Exception ignored) {}
                previewMediaPlayer = null;
            }
        }
        Thread t = previewThread;
        previewThread = null;
        if (t != null) {
            t.interrupt();
        }
    }
}
