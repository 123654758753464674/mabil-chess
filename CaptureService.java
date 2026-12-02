package com.mabil.chessguide;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.File;
import java.nio.ByteBuffer;

/**
 * 화면을 계속 찍어서(캡처) 체스판을 읽고, 내 차례가 되면 스톡피시한테 물어봐서
 * 초록 네모 두 개를 화면 위에 띄우는 서비스.
 */
public class CaptureService extends Service {
    public static final String ACTION_START = "com.mabil.chessguide.START";
    public static final String ACTION_STOP = "com.mabil.chessguide.STOP";
    private static final String TAG = "ChessGuide";
    private static final String CHANNEL = "chess_guide";
    private static final int TICK_MS = 350;        // 화면을 읽는 간격
    private static final int THINK_MS = 900;       // 스톡피시가 생각하는 시간
    private static final int REF_W = 1080, REF_H = 2340;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler worker;
    private HandlerThread thread;

    private WindowManager wm;
    private OverlayView overlay;
    private TextView bubble;
    private WindowManager.LayoutParams bubbleLp;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;

    private final Engine engine = new Engine();
    private final ModePicker picker = new ModePicker();
    private final GameTracker tracker = new GameTracker();
    private boolean engineOk = false;

    private int screenW, screenH;
    private volatile double boardLeft, boardTop, boardSize;
    private int locateTick = 0;
    private volatile boolean relocate = true;   // 체스판 위치를 다시 찾아야 하는지
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private String lastStatus = "";
    private volatile String promoMsg = null;   // 승급 추천 말풍선 (승급 선택창이 떠 있는 동안 유지)
    private volatile int promoVersion = -1;
    private static final String[] PROMO_TO = {"", "", "나이트로", "비숍으로", "룩으로", "퀸으로"};

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startAsForeground();   // startForegroundService()로 켰으면 꼭 바로 불러야 해
        if (running) return START_NOT_STICKY;

        int code = intent.getIntExtra("code", 0);
        @SuppressWarnings("deprecation")
        Intent data = intent.getParcelableExtra("data");
        if (data == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            setup(code, data);
        } catch (Throwable t) {
            Log.e(TAG, "setup failed", t);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "마빌마빌체스", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);

        Intent stop = new Intent(this, CaptureService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("마빌마빌체스 실행 중")
                .setContentText("이 알림을 누르면 꺼져요")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }
    }

    @SuppressWarnings("deprecation")
    private void setup(int code, Intent data) {
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;

        // 저장해 둔 체스판 좌표 (1080x2340 화면 기준)를 지금 화면 크기에 맞춘다
        SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        double l = sp.getFloat("left", 6.7f);
        double t = sp.getFloat("top", 785.6f);
        double s = sp.getFloat("size", 133.4f);
        double sx = screenW / (double) REF_W, sy = screenH / (double) REF_H;
        boardLeft = l * sx;
        boardTop = t * sy;
        boardSize = s * sx;

        // 화면 위에 올라가는 것들
        overlay = new OverlayView(this);
        overlay.setGeometry((float) boardLeft, (float) boardTop, (float) boardSize);
        WindowManager.LayoutParams olp = new WindowManager.LayoutParams(
                screenW, screenH,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        olp.gravity = Gravity.TOP | Gravity.START;
        olp.x = 0;
        olp.y = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            olp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        wm.addView(overlay, olp);

        buildBubble(dm.density);

        // 화면 캡처 시작 (안드로이드 14부터는 callback을 먼저 등록해야 해)
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(code, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        stopSelf();
                    }
                });
            }
        }, main);
        reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2);
        display = projection.createVirtualDisplay("chess-guide", screenW, screenH, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);

        thread = new HandlerThread("chess-worker");
        thread.start();
        worker = new Handler(thread.getLooper());
        running = true;
        setStatus("엔진 켜는 중... (처음엔 몇 초 걸려요)");

        worker.post(new Runnable() {
            @Override
            public void run() {
                File bin = new File(getApplicationInfo().nativeLibraryDir, "libstockfish.so");
                int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
                engineOk = engine.start(bin, threads, 128);
                if (engineOk) setStatus("준비 끝! 듀오링고 체스 판을 열어줘");
                else setStatus("엔진을 못 켰어요 (엔진 파일 확인)");
                worker.postDelayed(tick, TICK_MS);
            }
        });
    }

    private void buildBubble(float density) {
        bubble = new TextView(this);
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(13);
        int pad = (int) (8 * density);
        bubble.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC202020);
        bg.setCornerRadius(12 * density);
        bg.setStroke((int) (1.5f * density), 0x8038BDF8);
        bubble.setBackground(bg);
        bubble.setText("마빌마빌체스");

        bubbleLp = new WindowManager.LayoutParams(
                (int) (230 * density), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = (int) (12 * density);
        bubbleLp.y = (int) (screenH * 0.14);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private long downTime;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = bubbleLp.x;
                        startY = bubbleLp.y;
                        downTime = System.currentTimeMillis();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (Math.abs(dx) > 12 || Math.abs(dy) > 12) dragged = true;
                        if (dragged) {
                            bubbleLp.x = startX + (int) dx;
                            bubbleLp.y = startY + (int) dy;
                            wm.updateViewLayout(bubble, bubbleLp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            if (System.currentTimeMillis() - downTime > 800) {
                                stopSelf();            // 길게 누르면 끄기
                            } else {
                                togglePause();         // 짧게 누르면 일시정지/다시 시작
                            }
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
        wm.addView(bubble, bubbleLp);
    }

    private void togglePause() {
        paused = !paused;
        if (paused) {
            overlay.setHighlight(-1, -1);
            setStatus("일시정지 (눌러서 다시 시작, 길게 누르면 끄기)");
        } else {
            setStatus("다시 시작!");
        }
    }

    private void setStatus(final String text) {
        lastStatus = text;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (bubble != null) bubble.setText(text);
            }
        });
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try {
                if (!paused) step();
            } catch (Throwable t) {
                Log.e(TAG, "step failed", t);
            }
            if (running) worker.postDelayed(this, TICK_MS);
        }
    };

    private void step() {
        Image img = reader.acquireLatestImage();
        if (img == null) return;
        BoardReader.Observation ob;
        try {
            final Image.Plane plane = img.getPlanes()[0];
            final ByteBuffer buf = plane.getBuffer();
            final int rowStride = plane.getRowStride();
            final int pixelStride = plane.getPixelStride();
            final int w = img.getWidth(), h = img.getHeight();
            BoardReader.Pixels px = new BoardReader.Pixels() {
                @Override
                public int rgb(int x, int y) {
                    if (x < 0) x = 0;
                    if (y < 0) y = 0;
                    if (x >= w) x = w - 1;
                    if (y >= h) y = h - 1;
                    int o = y * rowStride + x * pixelStride;
                    return ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
                }
            };

            // 게임 중이 아닐 때(또는 헷갈릴 때)는 체스판이 어디 있는지 다시 찾아본다
            if (relocate || (!tracker.isInGame() && locateTick++ % 3 == 0)) {
                relocate = false;
                BoardLocator.Geo g = BoardLocator.locate(px, w, h);
                if (g != null && (Math.abs(g.left - boardLeft) > 2 || Math.abs(g.top - boardTop) > 2
                        || Math.abs(g.size - boardSize) > 1.5)) {
                    boardLeft = g.left;
                    boardTop = g.top;
                    boardSize = g.size;
                    tracker.reset();
                    final float fl = (float) g.left, ft = (float) g.top, fs = (float) g.size;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (overlay != null) {
                                overlay.setGeometry(fl, ft, fs);
                                overlay.setHighlight(-1, -1);
                            }
                        }
                    });
                }
            }
            ob = BoardReader.read(px, boardLeft, boardTop, boardSize);
        } finally {
            img.close();
        }

        GameTracker.Result r = tracker.update(ob);
        switch (r.type) {
            case GameTracker.SUGGEST:
                suggest(r);
                break;
            case GameTracker.UNSURE:
                if (promoMsg != null && promoVersion == tracker.version) {
                    setStatus(promoMsg);   // 승급 선택창이 판을 가리고 있는 거야. 추천 그대로 둔다
                    break;
                }
                relocate = true;   // 화면 모양이 바뀌었을 수도 있어서 체스판을 다시 찾아본다
                clearHighlight();
                if (r.text.length() > 0) setStatus(r.text);
                break;
            case GameTracker.CLEAR:
                clearHighlight();
                if (r.text.length() > 0) setStatus(r.text);
                if (r.outcome != 0) playOutcome(r.outcome);
                break;
            default:
                if (r.text.length() > 0 && !r.text.equals(lastStatus)) setStatus(r.text);
                break;
        }
    }

    private void suggest(GameTracker.Result r) {
        if (!engineOk) {
            setStatus("엔진이 없어서 추천을 못 해요");
            return;
        }
        final int version = tracker.version;
        SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        final int thinkMs = Math.max(300, Math.min(5000, sp.getInt("thinkMs", THINK_MS)));
        setStatus(r.text + " 생각하는 중...");
        final int mode = Math.max(0, Math.min(4, sp.getInt("mode", 0)));
        java.util.List<Engine.Cand> cands = engine.analyze(r.fen, thinkMs, ModePicker.candidateCount(mode));
        if (version != tracker.version) return; // 생각하는 사이에 판이 바뀌었으면 버린다
        if (cands == null || cands.isEmpty()) {
            setStatus("추천 수를 못 찾았어요");
            return;
        }
        Chess c = Chess.fromFen(r.fen);
        String uci = cands.get(0).uci;
        String modeNote = "";
        try {
            ModePicker.Pick pk = picker.pick(mode, c, cands,
                    sp.getInt("cbLeft", 5), sp.getInt("cbLimit", 400));
            if (pk.uci != null) uci = pk.uci;
            modeNote = pk.note;
        } catch (RuntimeException e) {
            // 모드 계산이 꼬이면 그냥 가장 강한 수를 쓴다
        }
        int m = c.parseUci(uci);
        if (m < 0) {
            setStatus("엔진이 이상한 수를 말했어요: " + uci);
            return;
        }
        final int fromIdx = tracker.screenIndexOf(Chess.from(m));
        final int toIdx = tracker.screenIndexOf(Chess.to(m));
        final int pr = Chess.promo(m);
        final String route = Chess.sq(Chess.from(m)) + " → " + Chess.sq(Chess.to(m));
        final String eval = evalText();
        final String msg = (pr != 0
                ? "👑 승급! " + route + "  " + PROMO_TO[pr] + " 바꿔!"
                : "내 차례! 추천: " + route)
                + (eval.isEmpty() ? "" : "\n" + eval)
                + (modeNote.isEmpty() ? "" : "\n" + modeNote);
        tracker.setHint(m);
        promoMsg = pr != 0 ? msg : null;
        promoVersion = version;

        // 앱에서 고른 색 (바로 바꿔도 다음 추천부터 적용돼)
        final int colStart = sp.getInt("colStart", 0xFF22C55E);
        final int colEnd = sp.getInt("colEnd", 0xFF38BDF8);
        final int alpha = OverlayView.clampAlpha(sp.getInt("fillAlpha", OverlayView.FILL_ALPHA));
        final int buzz = sp.getInt("buzz", 2);
        tracker.setTints(fromIdx, lumOf(colStart), toIdx, lumOf(colEnd), alpha / 255.0);

        main.post(new Runnable() {
            @Override
            public void run() {
                if (!paused) {
                    overlay.setFillAlpha(alpha);
                    overlay.setColors(colStart, colEnd);
                    overlay.setHighlight(fromIdx, toIdx);
                    popBubble();
                    Buzz.play(CaptureService.this, buzz, pr != 0);   // 신나는 진동! 승급이면 폭죽까지
                    Chime.playEvent(CaptureService.this, pr != 0 ? Chime.EV_PROMO : Chime.EV_SUGGEST);   // 노래!
                }
            }
        });
        setStatus(msg);
    }

    /** 엔진 점수를 알아보기 쉬운 말로 바꿔줘 (지금 둘 사람 = 나 기준) */
    private String evalText() {
        if (!engine.hasScore) return "";
        int mate = engine.lastMate;
        if (mate > 0) return "😎 이기는 중! " + mate + "수 안에 체크메이트 가능";
        if (mate < 0) return "😱 위험해! 상대가 " + (-mate) + "수 안에 체크메이트 노려";
        int cp = engine.lastCp;
        if (cp >= 300) return "😎 많이 이기는 중";
        if (cp >= 100) return "🙂 조금 이기는 중";
        if (cp > -100) return "😐 비슷해";
        if (cp > -300) return "😥 조금 지는 중";
        return "😱 많이 지는 중";
    }

    /** 판이 끝났을 때: 이기면 신나게, 지면 짧게 */
    private void playOutcome(final int outcome) {
        SharedPreferences sp = getSharedPreferences("cfg", MODE_PRIVATE);
        final int buzz = sp.getInt("buzz", 2);
        main.post(new Runnable() {
            @Override
            public void run() {
                if (paused) return;
                if (outcome == GameTracker.WIN) {
                    popBubble();
                    Buzz.play(CaptureService.this, buzz, true);
                    Chime.playEvent(CaptureService.this, Chime.EV_WIN);
                } else if (outcome == GameTracker.LOSE) {
                    Buzz.play(CaptureService.this, buzz == 0 ? 0 : 1, false);
                    Chime.playEvent(CaptureService.this, Chime.EV_LOSE);
                }
            }
        });
    }

    /** 새 추천이 뜰 때 말풍선이 통통 튀어서 눈에 띄게 해줘 */
    private void popBubble() {
        if (bubble == null) return;
        bubble.animate().cancel();
        bubble.setScaleX(1f);
        bubble.setScaleY(1f);
        bubble.animate().scaleX(1.12f).scaleY(1.12f).setDuration(110)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        bubble.animate().scaleX(1f).scaleY(1f).setDuration(260)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
                    }
                }).start();
    }

    private static double lumOf(int color) {
        return 0.299 * ((color >> 16) & 255) + 0.587 * ((color >> 8) & 255) + 0.114 * (color & 255);
    }

    private void clearHighlight() {
        promoMsg = null;
        tracker.clearTints();
        main.post(new Runnable() {
            @Override
            public void run() {
                if (overlay != null) overlay.setHighlight(-1, -1);
            }
        });
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            if (worker != null) worker.removeCallbacksAndMessages(null);
            if (thread != null) thread.quitSafely();
            engine.stop();
            if (display != null) display.release();
            if (reader != null) reader.close();
            if (projection != null) projection.stop();
            Chime.stop();
            if (wm != null) {
                if (overlay != null) wm.removeView(overlay);
                if (bubble != null) wm.removeView(bubble);
            }
        } catch (Throwable t) {
            Log.e(TAG, "cleanup failed", t);
        }
        super.onDestroy();
    }
}
