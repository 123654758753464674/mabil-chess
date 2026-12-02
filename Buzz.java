package com.mabil.chessguide;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/** 내 차례 추천이 뜰 때 폰이 신나게 부르르 떠는 진동 모음 */
public final class Buzz {
    private Buzz() {}

    public static final String[] NAMES = {
            "끄기 (진동 안 함)",
            "두근두근 💓",
            "드럼 두두두둥 🥁",
            "번개 지직 ⚡",
            "폭죽 팡팡팡 🎆"
    };

    // 시간표: 쉬기, 떨기, 쉬기, 떨기 ... (밀리초)
    private static final long[][] TIMES = {
            {},
            {0, 70, 90, 150, 380, 70, 90, 150},
            {0, 45, 55, 45, 55, 45, 55, 110, 110, 220},
            {0, 30, 30, 40, 30, 60, 30, 90, 30, 150},
            {0, 30, 40, 30, 40, 30, 120, 70, 50, 70, 50, 70, 120, 250}
    };
    // 떠는 순간의 세기 (1~255)
    private static final int[][] POWER = {
            {},
            {110, 255, 110, 255},
            {190, 190, 190, 255, 255},
            {60, 110, 160, 210, 255},
            {120, 160, 200, 255, 255, 255, 255}
    };

    private static Vibrator vibrator(Context c) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager) c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm == null ? null : vm.getDefaultVibrator();
        }
        return (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
    }

    /** style: 0=끄기, 1~4 = 진동 모양. celebrate=true면 끝에 폭죽을 한 번 더 터뜨려 (승급할 때!) */
    public static void play(Context c, int style, boolean celebrate) {
        if (style <= 0 || style >= TIMES.length) return;
        Vibrator v = vibrator(c);
        if (v == null || !v.hasVibrator()) return;

        long[] t = TIMES[style];
        int[] p = POWER[style];
        if (celebrate && style != 4) {
            long[] ft = TIMES[4].clone();
            ft[0] = 250;   // 앞 진동과 살짝 떨어뜨리기
            t = concat(t, ft);
            p = concat(p, POWER[4]);
        }

        // 쉬는 칸은 세기 0, 떠는 칸은 위 세기를 넣는다
        int[] amps = new int[t.length];
        int k = 0;
        for (int i = 0; i < t.length; i++) {
            amps[i] = (i % 2 == 1) ? p[k++] : 0;
        }
        try {
            VibrationEffect e = v.hasAmplitudeControl()
                    ? VibrationEffect.createWaveform(t, amps, -1)
                    : VibrationEffect.createWaveform(t, -1);
            v.cancel();
            v.vibrate(e);
        } catch (Throwable ignored) {
            // 진동이 안 돼도 앱은 계속 돌아가야 해
        }
    }

    private static long[] concat(long[] a, long[] b) {
        long[] r = new long[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private static int[] concat(int[] a, int[] b) {
        int[] r = new int[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
