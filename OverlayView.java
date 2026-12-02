package com.mabil.chessguide;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** 화면 전체 위에 투명하게 깔리고, 반투명 네모 두 개(출발 칸, 도착 칸)만 빛나게 그려주는 뷰 */
public class OverlayView extends View {
    /** 네모 안쪽 색의 기본 진하기 (0~255). 앱에서 15~50% 사이로 바꿀 수 있고, 말 색을 읽을 때 이 값을 보정해서 써 */
    public static final int FILL_ALPHA = 0x4D;
    public static final int MIN_ALPHA_PCT = 15, MAX_ALPHA_PCT = 50;

    public static int clampAlpha(int a) {
        int lo = MIN_ALPHA_PCT * 255 / 100, hi = MAX_ALPHA_PCT * 255 / 100;
        return Math.max(lo, Math.min(hi, a));
    }


    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float left, top, size;
    private int fromIdx = -1, toIdx = -1;
    private int fromColor = 0xFF22C55E, toColor = 0xFF38BDF8;
    private float pulse = 1f;
    private int fillAlpha = FILL_ALPHA;
    private ValueAnimator anim;

    public OverlayView(Context c) {
        super(c);
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(6f);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(3f);
    }

    public void setGeometry(float left, float top, float size) {
        this.left = left;
        this.top = top;
        this.size = size;
        invalidate();
    }

    public void setFillAlpha(int a) {
        this.fillAlpha = clampAlpha(a);
        invalidate();
    }

    public void setColors(int fromColor, int toColor) {
        this.fromColor = fromColor;
        this.toColor = toColor;
        invalidate();
    }

    /** 화면 칸 번호(0~63)로 출발 칸, 도착 칸을 정한다. -1이면 지우기 */
    public void setHighlight(int fromIdx, int toIdx) {
        this.fromIdx = fromIdx;
        this.toIdx = toIdx;
        if (fromIdx < 0 && toIdx < 0) stopPulse();
        else startPulse();
        invalidate();
    }

    private void startPulse() {
        if (anim != null) return;
        anim = ValueAnimator.ofFloat(0.55f, 1f);
        anim.setDuration(1100);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                pulse = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    private void stopPulse() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        drawSquare(canvas, fromIdx, fromColor);
        drawSquare(canvas, toIdx, toColor);
    }

    private void drawSquare(Canvas canvas, int idx, int color) {
        if (idx < 0 || idx > 63) return;
        int row = idx / 8, col = idx % 8;
        float x = left + col * size;
        float y = top + row * size;
        float x0 = x + 3, y0 = y + 3, x1 = x + size - 3, y1 = y + size - 3;
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);

        // 살짝 빛나는 테두리 (바깥으로 퍼지는 은은한 빛, 최대 약 10px)
        for (int i = 1; i <= 4; i++) {
            float grow = i * 2.5f;
            int a = (int) (60 * pulse * (5 - i) / 4f);
            glow.setColor(Color.argb(a, r, g, b));
            canvas.drawRect(x0 - grow, y0 - grow, x1 + grow, y1 + grow, glow);
        }
        // 안쪽 색
        fill.setColor(Color.argb(fillAlpha, r, g, b));
        canvas.drawRect(x0, y0, x1, y1, fill);
        // 또렷한 테두리 (숨 쉬듯 살짝 밝아졌다 어두워져)
        stroke.setColor(Color.argb((int) (150 + 80 * pulse), r, g, b));
        canvas.drawRect(x0, y0, x1, y1, stroke);
    }
}
