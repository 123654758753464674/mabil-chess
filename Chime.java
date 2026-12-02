package com.mabil.chessguide;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;

/** 상황별로 짧은 노래를 틀어준다. 소리를 늘리려면 NAMES와 RES 끝에 한 줄씩 추가하면 돼 */
public final class Chime {
    private Chime() {}

    public static final String[] NAMES = {
            "TIDAL WAVE (2초)",
            "Amethyst (4초)",
            "Future Funk Demon (3초)",
            "Mizureta (3초)"
    };
    private static final int[] RES = {
            R.raw.sound_tidal, R.raw.sound_amethyst, R.raw.sound_futurefunk, R.raw.sound_mizureta
    };

    // 상황 4가지: 내 차례 추천 / 승급 / 내가 이김 / 내가 짐
    public static final int EV_SUGGEST = 0, EV_PROMO = 1, EV_WIN = 2, EV_LOSE = 3;
    public static final String[] EVENT_NAMES = {"내 차례 추천", "승급 추천", "내가 이겼을 때", "내가 졌을 때"};
    private static final String[] KEYS = {"snd_suggest", "snd_promo", "snd_win", "snd_lose"};
    private static final int[] DEFAULTS = {0, 2, 1, 3};   // 처음에 누가 어떤 노래인지

    private static MediaPlayer current;

    /** 상황에 맞는 소리 번호 (-1이면 소리 없음) */
    public static int choice(SharedPreferences sp, int event) {
        int v = sp.getInt(KEYS[event], DEFAULTS[event]);
        return v >= RES.length ? DEFAULTS[event] : v;
    }

    public static void setChoice(SharedPreferences sp, int event, int sound) {
        sp.edit().putInt(KEYS[event], sound).apply();
    }

    /** 설정에서 켜져 있으면, 이 상황에 고른 소리를 틀어준다 */
    public static void playEvent(Context c, int event) {
        SharedPreferences sp = c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
        if (!sp.getBoolean("soundOn", true)) return;
        play(c, choice(sp, event), sp.getInt("soundVol", 70));
    }

    /** volumePct: 0~100 */
    public static synchronized void play(Context c, int index, int volumePct) {
        if (index < 0 || index >= RES.length || volumePct <= 0) return;
        stop();
        try {
            AssetFileDescriptor afd = c.getResources().openRawResourceFd(RES[index]);
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            afd.close();
            float v = Math.max(0f, Math.min(1f, volumePct / 100f));
            mp.setVolume(v, v);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    release(m);
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    release(m);
                    return true;
                }
            });
            mp.prepare();
            mp.start();
            current = mp;
        } catch (Throwable ignored) {
            // 소리가 안 나도 앱은 계속 돌아가야 해
        }
    }

    public static synchronized void stop() {
        if (current != null) {
            release(current);
            current = null;
        }
    }

    private static synchronized void release(MediaPlayer m) {
        try {
            m.release();
        } catch (Throwable ignored) {
        }
        if (current == m) current = null;
    }
}
