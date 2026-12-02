package com.mabil.chessguide;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.content.res.ColorStateList;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1001;
    private static final int REQ_NOTI = 1002;

    // 앱 색깔
    private static final int NAVY = 0xFF1E3A8A;
    private static final int GREEN = 0xFF16A34A;
    private static final int BG = 0xFFF3F6FF;
    private static final int TEXT = 0xFF1F2937;
    private static final int TEXT_SUB = 0xFF4B5563;
    private static final int GLOW_BLUE = 0xFF6F8FE8;

    // 고를 수 있는 색 7가지 (초록, 하늘, 보라, 분홍, 주황, 노랑, 빨강)
    private static final int[] PALETTE = {
            0xFF22C55E, 0xFF38BDF8, 0xFFA78BFA, 0xFFF472B6, 0xFFFB923C, 0xFFFACC15, 0xFFF87171
    };
    private static final String[] PALETTE_NAMES = {"초록", "하늘", "보라", "분홍", "주황", "노랑", "빨강"};

    private EditText etLeft, etTop, etSize;
    private TextView tvEngine;
    private PreviewView preview;
    private View[] startSwatches = new View[PALETTE.length];
    private View[] endSwatches = new View[PALETTE.length];
    private int selStart, selEnd, selBuzz, alphaPct;
    private TextView tvAlpha, tvVol, tvThink;
    private final TextView[] eventRows = new TextView[Chime.EVENT_NAMES.length];
    private final TextView[] buzzRows = new TextView[Buzz.NAMES.length];
    private float density;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;

        SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        selStart = indexOfColor(sp.getInt("colStart", PALETTE[0]), 0);
        selEnd = indexOfColor(sp.getInt("colEnd", PALETTE[1]), 1);
        selBuzz = Math.max(0, Math.min(Buzz.NAMES.length - 1, sp.getInt("buzz", 2)));
        alphaPct = Math.round(OverlayView.clampAlpha(sp.getInt("fillAlpha", OverlayView.FILL_ALPHA)) * 100f / 255f);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(40), dp(16), dp(32));
        root.setClipChildren(false);
        scroll.addView(root);

        // ---- 맨 위: 로고 + 제목 ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.mabil_head);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setPadding(dp(7), dp(7), dp(7), dp(7));
        logo.setBackground(rounded(NAVY, 14, 0));
        glow(logo, 0xFF22C55E, 10);
        header.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        TextView title = label("마빌마빌체스", 24, NAVY, true);
        title.setShadowLayer(dp(8), 0, 0, 0xAA6F8FE8);
        TextView sub = label("빛나는 네모로 다음 수를 알려줘", 13, TEXT_SUB, false);
        titles.addView(title);
        titles.addView(sub);
        header.addView(titles);
        root.addView(header);

        // ---- 엔진 상태 알약 ----
        tvEngine = new TextView(this);
        tvEngine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvEngine.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.topMargin = dp(14);
        pillLp.leftMargin = dp(4);
        root.addView(tvEngine, pillLp);

        // ---- 1단계 ----
        LinearLayout c1 = card(root);
        c1.addView(stepTitle("1", "권한 허용"));
        c1.addView(label("다른 앱 위에 네모를 띄울 수 있게 해줘", 13, TEXT_SUB, false));
        Button b1 = button("다른 앱 위에 표시 허용하기", 0xFFE8EEFF, NAVY, 0);
        glow(b1, GLOW_BLUE, 3);
        b1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "이미 허용되어 있어!", Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                }
            }
        });
        c1.addView(b1, buttonLp());

        // ---- 2단계 ----
        LinearLayout c2 = card(root);
        c2.addView(stepTitle("2", "시작하기"));
        c2.addView(label("화면 녹화 창이 뜨면 '전체 화면'을 골라줘. 그다음 듀오링고 체스를 열면 돼", 13, TEXT_SUB, false));
        Button b2 = button("시작하기", GREEN, Color.WHITE, 0);
        glow(b2, 0xFF22C55E, 10);
        b2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onStartClicked();
            }
        });
        c2.addView(b2, buttonLp());
        Button b3 = button("끄기", Color.WHITE, 0xFFB91C1C, 0xFFFECACA);
        glow(b3, 0xFFF87171, 4);
        b3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startService(new Intent(MainActivity.this, CaptureService.class).setAction(CaptureService.ACTION_STOP));
            }
        });
        c2.addView(b3, buttonLp());

        // ---- 색 고르기 ----
        LinearLayout c3 = card(root);
        c3.addView(stepTitle("3", "네모 색 고르기"));
        c3.addView(label("움직일 말 칸과 도착할 칸의 색을 따로 골라. 다음 추천부터 바로 바뀌어", 13, TEXT_SUB, false));
        preview = new PreviewView(this);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(96));
        pvLp.topMargin = dp(10);
        c3.addView(preview, pvLp);

        TextView l1 = label("출발 칸 (움직일 말)", 13, TEXT, true);
        l1.setPadding(0, dp(12), 0, dp(6));
        c3.addView(l1);
        c3.addView(swatchRow(startSwatches, true));
        TextView l2 = label("도착 칸 (가야 할 곳)", 13, TEXT, true);
        l2.setPadding(0, dp(12), 0, dp(6));
        c3.addView(l2);
        c3.addView(swatchRow(endSwatches, false));
        refreshSwatches();

        // ---- 네모 진하기 ----
        LinearLayout c5 = card(root);
        c5.addView(stepTitle("4", "네모 진하기"));
        c5.addView(label("연하게 하면 말이 잘 보이고, 진하게 하면 네모가 또렷해. 위 미리보기에 바로 보여", 13, TEXT_SUB, false));
        tvAlpha = label("", 15, NAVY, true);
        tvAlpha.setGravity(Gravity.CENTER);
        tvAlpha.setPadding(0, dp(10), 0, 0);
        c5.addView(tvAlpha);
        SeekBar bar = new SeekBar(this);
        bar.setMax(OverlayView.MAX_ALPHA_PCT - OverlayView.MIN_ALPHA_PCT);
        bar.setProgress(alphaPct - OverlayView.MIN_ALPHA_PCT);
        bar.setProgressTintList(ColorStateList.valueOf(NAVY));
        bar.setThumbTintList(ColorStateList.valueOf(NAVY));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                alphaPct = OverlayView.MIN_ALPHA_PCT + progress;
                int a = OverlayView.clampAlpha(Math.round(alphaPct * 255f / 100f));
                getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("fillAlpha", a).apply();
                refreshAlpha();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {}
        });
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        barLp.topMargin = dp(4);
        c5.addView(bar, barLp);
        LinearLayout ends = new LinearLayout(this);
        ends.setOrientation(LinearLayout.HORIZONTAL);
        TextView e1 = label("연하게", 12, TEXT_SUB, false);
        TextView e2 = label("진하게", 12, TEXT_SUB, false);
        e2.setGravity(Gravity.END);
        ends.addView(e1, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ends.addView(e2, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        c5.addView(ends);
        refreshAlpha();

        // ---- 진동 ----
        LinearLayout c6 = card(root);
        c6.addView(stepTitle("5", "진동으로 알려주기"));
        c6.addView(label("내 차례 추천이 뜰 때 폰이 부르르! 눌러서 미리 느껴봐. 승급할 땐 폭죽 진동이 덧붙어", 13, TEXT_SUB, false));
        for (int i = 0; i < Buzz.NAMES.length; i++) {
            final int index = i;
            TextView row = label(Buzz.NAMES[i], 15, TEXT, true);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(8);
            c6.addView(row, rlp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selBuzz = index;
                    getSharedPreferences("cfg", MODE_PRIVATE).edit().putInt("buzz", index).apply();
                    refreshBuzz();
                    Buzz.play(MainActivity.this, index, false);
                }
            });
            buzzRows[i] = row;
        }
        refreshBuzz();

        // ---- 소리 ----
        final SharedPreferences sound = getSharedPreferences("cfg", MODE_PRIVATE);
        LinearLayout c7 = card(root);
        c7.addView(stepTitle("6", "소리로 알려주기"));
        c7.addView(label("추천이 뜰 때, 승급할 때, 판이 끝났을 때 노래가 짧게 나와. 상황마다 다른 노래를 고를 수 있어", 13, TEXT_SUB, false));
        Switch sw = new Switch(this);
        sw.setText("소리 켜기");
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sw.setTextColor(TEXT);
        sw.setChecked(sound.getBoolean("soundOn", true));
        sw.setPadding(0, dp(10), 0, dp(4));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                sound.edit().putBoolean("soundOn", on).apply();
            }
        });
        c7.addView(sw);
        tvVol = label("", 14, NAVY, true);
        tvVol.setPadding(0, dp(8), 0, 0);
        c7.addView(tvVol);
        SeekBar vol = new SeekBar(this);
        vol.setMax(100);
        vol.setProgress(sound.getInt("soundVol", 70));
        vol.setProgressTintList(ColorStateList.valueOf(NAVY));
        vol.setThumbTintList(ColorStateList.valueOf(NAVY));
        tvVol.setText("소리 크기 " + vol.getProgress() + "%");
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                sound.edit().putInt("soundVol", progress).apply();
                tvVol.setText("소리 크기 " + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                Chime.play(MainActivity.this, 0, s.getProgress());
            }
        });
        c7.addView(vol, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        TextView evHint = label("아래 줄을 누르면 소리가 바뀌고 바로 들려줘 (끝까지 가면 '소리 없음')", 12, TEXT_SUB, false);
        evHint.setPadding(0, dp(10), 0, 0);
        c7.addView(evHint);
        for (int e = 0; e < Chime.EVENT_NAMES.length; e++) {
            final int event = e;
            final TextView row = label("", 15, TEXT, true);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setBackground(rounded(0xFFF3F6FF, 12, 0xFFD5DDF0));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(8);
            c7.addView(row, rlp);
            eventRows[e] = row;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cur = Chime.choice(sound, event);
                    int next = cur + 1 >= Chime.NAMES.length ? -1 : cur + 1;
                    Chime.setChoice(sound, event, next);
                    refreshEvents();
                    Chime.play(MainActivity.this, next, sound.getInt("soundVol", 70));
                }
            });
        }
        refreshEvents();

        // ---- 엔진 생각 시간 ----
        LinearLayout c8 = card(root);
        c8.addView(stepTitle("7", "엔진 생각 시간"));
        c8.addView(label("오래 생각할수록 더 강한 수를 찾아. 대신 추천이 늦게 떠", 13, TEXT_SUB, false));
        tvThink = label("", 15, NAVY, true);
        tvThink.setGravity(Gravity.CENTER);
        tvThink.setPadding(0, dp(10), 0, 0);
        c8.addView(tvThink);
        SeekBar think = new SeekBar(this);
        think.setMax(25);   // 0.5초 ~ 3.0초, 0.1초 단위
        int curMs = Math.max(500, Math.min(3000, sound.getInt("thinkMs", 900)));
        think.setProgress((curMs - 500) / 100);
        think.setProgressTintList(ColorStateList.valueOf(NAVY));
        think.setThumbTintList(ColorStateList.valueOf(NAVY));
        tvThink.setText(thinkLabel(curMs));
        think.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int ms = 500 + progress * 100;
                sound.edit().putInt("thinkMs", ms).apply();
                tvThink.setText(thinkLabel(ms));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        c8.addView(think, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        LinearLayout tEnds = new LinearLayout(this);
        tEnds.setOrientation(LinearLayout.HORIZONTAL);
        TextView t1 = label("빠르게", 12, TEXT_SUB, false);
        TextView t2 = label("더 강하게", 12, TEXT_SUB, false);
        t2.setGravity(Gravity.END);
        tEnds.addView(t1, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tEnds.addView(t2, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        c8.addView(tEnds);

        // ---- 모드 고르기 ----
        LinearLayout c9 = card(root);
        c9.addView(stepTitle("8", "모드 고르기"));
        c9.addView(label("재미로 즐기는 모드야. 듀오링고 AI 연습판에서만 써! 기본이 아니면 같은 생각 시간에 후보 여러 개를 보니까 수가 아주 조금 약해질 수 있어", 13, TEXT_SUB, false));
        for (int i = 0; i < ModePicker.NAMES.length; i++) {
            final int mi = i;
            final TextView row = label("", 15, TEXT, true);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(8);
            c9.addView(row, mlp);
            modeRows[i] = row;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sound.edit().putInt("mode", mi).apply();
                    refreshModes();
                }
            });
        }
        refreshModes();
        tvCbLeft = label("", 14, NAVY, true);
        tvCbLeft.setPadding(0, dp(14), 0, 0);
        c9.addView(tvCbLeft);
        c9.addView(label("역전 쇼: 내 말이 이만큼 남으면 반격 시작", 12, TEXT_SUB, false));
        SeekBar cbLeft = new SeekBar(this);
        cbLeft.setMax(5);   // 3~8개
        cbLeft.setProgress(Math.max(3, Math.min(8, sound.getInt("cbLeft", 5))) - 3);
        cbLeft.setProgressTintList(ColorStateList.valueOf(NAVY));
        cbLeft.setThumbTintList(ColorStateList.valueOf(NAVY));
        tvCbLeft.setText("반격 시작: 내 말 " + (cbLeft.getProgress() + 3) + "개 남았을 때");
        cbLeft.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                sound.edit().putInt("cbLeft", progress + 3).apply();
                tvCbLeft.setText("반격 시작: 내 말 " + (progress + 3) + "개 남았을 때");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        c9.addView(cbLeft, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        tvCbLimit = label("", 14, NAVY, true);
        tvCbLimit.setPadding(0, dp(10), 0, 0);
        c9.addView(tvCbLimit);
        c9.addView(label("역전 쇼: 이만큼(말 점수) 넘게 밀리면 더 안 밀리고 바로 반격. 크게 하면 더 극적이지만 진짜 질 수도 있어", 12, TEXT_SUB, false));
        SeekBar cbLimit = new SeekBar(this);
        cbLimit.setMax(7);   // 1.0~8.0 말 점수 (100 = 폰 1개)
        cbLimit.setProgress(Math.max(100, Math.min(800, sound.getInt("cbLimit", 400))) / 100 - 1);
        cbLimit.setProgressTintList(ColorStateList.valueOf(NAVY));
        cbLimit.setThumbTintList(ColorStateList.valueOf(NAVY));
        tvCbLimit.setText(limitLabel((cbLimit.getProgress() + 1) * 100));
        cbLimit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int v = (progress + 1) * 100;
                sound.edit().putInt("cbLimit", v).apply();
                tvCbLimit.setText(limitLabel(v));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        c9.addView(cbLimit, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        // ---- 체스판 좌표 ----
        LinearLayout c4 = card(root);
        c4.addView(stepTitle("•", "체스판 좌표"));
        c4.addView(label("앱이 스스로 찾아. 안 맞을 때만 고쳐줘 (1080x2340 화면 기준)", 13, TEXT_SUB, false));
        etLeft = number("왼쪽 끝 x", sp.getFloat("left", 6.7f), c4);
        etTop = number("위쪽 끝 y", sp.getFloat("top", 785.6f), c4);
        etSize = number("한 칸 크기", sp.getFloat("size", 133.4f), c4);
        Button save = button("좌표 저장", 0xFFE8EEFF, NAVY, 0);
        glow(save, GLOW_BLUE, 3);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (saveCoords()) Toast.makeText(MainActivity.this, "저장했어!", Toast.LENGTH_SHORT).show();
            }
        });
        c4.addView(save, buttonLp());

        TextView foot = label("듀오링고 AI랑 연습할 때만 쓰자", 12, 0xFF6B7280, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(18), 0, 0);
        root.addView(foot);

        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTI);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        File bin = new File(getApplicationInfo().nativeLibraryDir, "libstockfish.so");
        boolean ok = bin.exists();
        tvEngine.setText(ok ? "●  엔진 준비됨 (스톡피시)" : "●  엔진 파일이 없어요 (설명서 확인)");
        tvEngine.setTextColor(ok ? 0xFF14532D : 0xFF7F1D1D);
        tvEngine.setBackground(rounded(ok ? 0xFFDCFCE7 : 0xFFFEE2E2, 20, 0));
        glow(tvEngine, ok ? 0xFF22C55E : 0xFFF87171, 5);
    }

    private final TextView[] modeRows = new TextView[ModePicker.NAMES.length];
    private TextView tvCbLeft, tvCbLimit;

    private void refreshModes() {
        int cur = getSharedPreferences("cfg", MODE_PRIVATE).getInt("mode", 0);
        for (int i = 0; i < modeRows.length; i++) {
            boolean on = i == cur;
            modeRows[i].setText((on ? "✅ " : "⬜ ") + ModePicker.NAMES[i] + "\n" + ModePicker.DESCS[i]);
            modeRows[i].setBackground(rounded(on ? 0xFFDCFCE7 : 0xFFF3F6FF, 12, on ? 0xFF22C55E : 0xFFD5DDF0));
        }
    }

    private String limitLabel(int cp) {
        return "버틸 한계: 말 점수 " + (cp / 100) + "점 (폰 " + (cp / 100) + "개 정도)";
    }

    private String thinkLabel(int ms) {
        return "한 수에 " + (ms / 1000) + "." + ((ms % 1000) / 100) + "초 생각해";
    }

    private void refreshEvents() {
        SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        for (int e = 0; e < eventRows.length; e++) {
            int c = Chime.choice(sp, e);
            eventRows[e].setText(Chime.EVENT_NAMES[e] + "  ▸  " + (c < 0 ? "소리 없음" : Chime.NAMES[c]));
        }
    }

    private void refreshAlpha() {
        if (tvAlpha != null) tvAlpha.setText("진하기 " + alphaPct + "%");
        if (preview != null) preview.setFillAlpha(OverlayView.clampAlpha(Math.round(alphaPct * 255f / 100f)));
    }

    private void refreshBuzz() {
        for (int i = 0; i < buzzRows.length; i++) {
            boolean on = i == selBuzz;
            buzzRows[i].setBackground(rounded(on ? 0xFFE8EEFF : Color.WHITE, 12, on ? NAVY : 0xFFD5DDF0));
            buzzRows[i].setTextColor(on ? NAVY : TEXT);
            glow(buzzRows[i], on ? GLOW_BLUE : 0xFFD5DDF0, on ? 6 : 1);
        }
    }

    // ---------------- 색 고르기 ----------------
    private int indexOfColor(int color, int fallback) {
        for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == color) return i;
        return fallback;
    }

    private LinearLayout swatchRow(View[] views, final boolean isStart) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        for (int i = 0; i < PALETTE.length; i++) {
            final int index = i;
            View v = new View(this);
            v.setContentDescription(PALETTE_NAMES[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            lp.leftMargin = dp(3);
            lp.rightMargin = dp(3);
            row.addView(v, lp);
            v.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (isStart) selStart = index;
                    else selEnd = index;
                    getSharedPreferences("cfg", MODE_PRIVATE).edit()
                            .putInt("colStart", PALETTE[selStart])
                            .putInt("colEnd", PALETTE[selEnd]).apply();
                    refreshSwatches();
                }
            });
            views[i] = v;
        }
        return row;
    }

    private void refreshSwatches() {
        for (int i = 0; i < PALETTE.length; i++) {
            styleSwatch(startSwatches[i], PALETTE[i], i == selStart);
            styleSwatch(endSwatches[i], PALETTE[i], i == selEnd);
        }
        if (preview != null) preview.setColors(PALETTE[selStart], PALETTE[selEnd]);
    }

    private void styleSwatch(View v, int color, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(18));
        g.setStroke(selected ? dp(3) : dp(1), selected ? NAVY : 0x22000000);
        v.setBackground(g);
        glow(v, color, selected ? 9 : 3);
        v.setScaleX(selected ? 1.08f : 1f);
        v.setScaleY(selected ? 1.08f : 1f);
    }

    // ---------------- 시작/저장 ----------------
    private boolean saveCoords() {
        try {
            float l = Float.parseFloat(etLeft.getText().toString().trim());
            float t = Float.parseFloat(etTop.getText().toString().trim());
            float s = Float.parseFloat(etSize.getText().toString().trim());
            getSharedPreferences("cfg", MODE_PRIVATE).edit()
                    .putFloat("left", l).putFloat("top", t).putFloat("size", s).apply();
            return true;
        } catch (NumberFormatException e) {
            Toast.makeText(this, "숫자만 넣어줘", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private void onStartClicked() {
        if (!saveCoords()) return;
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "먼저 1단계를 해줘!", Toast.LENGTH_LONG).show();
            return;
        }
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, CaptureService.class)
                        .setAction(CaptureService.ACTION_START)
                        .putExtra("code", resultCode)
                        .putExtra("data", data);
                startForegroundService(svc);
                moveTaskToBack(true);
            } else {
                Toast.makeText(this, "화면 녹화를 허용해야 해!", Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------------- 화면 만들기 도우미 ----------------
    private int dp(float v) {
        return (int) (v * density + 0.5f);
    }

    /** 뷰 아래에 색깔 있는 은은한 빛(그림자)을 깐다. 안드로이드 9 이상에서만 색이 나와 */
    private void glow(View v, int color, float elevDp) {
        v.setElevation(dp(elevDp));
        if (Build.VERSION.SDK_INT >= 28) {
            v.setOutlineSpotShadowColor(color);
            v.setOutlineAmbientShadowColor(color);
        }
    }

    private GradientDrawable rounded(int color, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), Typeface.BOLD);
        return t;
    }

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.setClipChildren(false);
        c.setBackground(rounded(Color.WHITE, 18, 0xFFE1E7F5));
        glow(c, GLOW_BLUE, 3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        root.addView(c, lp);
        return c;
    }

    private LinearLayout stepTitle(String num, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(6));
        TextView n = label(num, 13, Color.WHITE, true);
        n.setGravity(Gravity.CENTER);
        n.setBackground(rounded(NAVY, 12, 0));
        row.addView(n, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView t = label(text, 16, TEXT, true);
        t.setPadding(dp(8), 0, 0, 0);
        row.addView(t);
        return row;
    }

    private Button button(String s, int bgColor, int textColor, int strokeColor) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(textColor);
        b.setTypeface(b.getTypeface(), Typeface.BOLD);
        b.setBackground(rounded(bgColor, 14, strokeColor));
        b.setStateListAnimator(null);
        return b;
    }

    private LinearLayout.LayoutParams buttonLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = dp(10);
        return lp;
    }

    private EditText number(String labelText, float value, LinearLayout parent) {
        TextView l = label(labelText, 12, TEXT_SUB, false);
        l.setPadding(0, dp(8), 0, 0);
        parent.addView(l);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setText(String.valueOf(value));
        e.setTextColor(TEXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setPadding(dp(10), 0, dp(10), 0);
        e.setBackground(rounded(Color.WHITE, 10, 0xFFD5DDF0));
        parent.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));
        return e;
    }

    /** 고른 색이 어떻게 보이는지 미리 보여주는 작은 체스판 */
    private static class PreviewView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int startColor = 0xFF22C55E, endColor = 0xFF38BDF8;
        private int fillAlpha = OverlayView.FILL_ALPHA;

        void setFillAlpha(int a) {
            fillAlpha = a;
            invalidate();
        }

        PreviewView(Context c) {
            super(c);
        }

        void setColors(int s, int e) {
            startColor = s;
            endColor = e;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            int cols = 8, rows = 2;
            float cell = Math.min(w / cols, h / rows);
            float x0 = (w - cell * cols) / 2f, y0 = (h - cell * rows) / 2f;
            p.setStyle(Paint.Style.FILL);
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    p.setColor(((r + c) % 2 == 0) ? 0xFFFFFFFF : 0xFFE7ECF6);
                    cv.drawRect(x0 + c * cell, y0 + r * cell, x0 + (c + 1) * cell, y0 + (r + 1) * cell, p);
                }
            }
            drawMark(cv, x0 + 1 * cell, y0 + 1 * cell, cell, startColor);
            drawMark(cv, x0 + 5 * cell, y0 + 0 * cell, cell, endColor);
        }

        private void drawMark(Canvas cv, float x, float y, float s, int color) {
            int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3f);
            for (int i = 1; i <= 4; i++) {
                float grow = i * 2.5f;
                p.setColor(Color.argb(60 * (5 - i) / 4, r, g, b));
                cv.drawRect(x + 3 - grow, y + 3 - grow, x + s - 3 + grow, y + s - 3 + grow, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(fillAlpha, r, g, b));
            cv.drawRect(x + 3, y + 3, x + s - 3, y + s - 3, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5f);
            p.setColor(Color.argb(230, r, g, b));
            cv.drawRect(x + 3, y + 3, x + s - 3, y + s - 3, p);
        }
    }
}
