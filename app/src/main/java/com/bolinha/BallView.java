package com.bolinha;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** O personagem: círculo laranja com olhões brancos, todo desenhado por código. */
public class BallView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long jumpStart = -1000;
    private boolean thinking;

    public BallView(Context c) { super(c); }

    public void jump() { jumpStart = SystemClock.uptimeMillis(); invalidate(); }

    public void setThinking(boolean t) { thinking = t; invalidate(); }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float w = getWidth(), h = getHeight();
        float r = w * 0.38f;
        float breath = (float) Math.sin(now / 500.0) * 0.03f;
        float lift = 0;
        long j = now - jumpStart;
        if (j < 500) lift = (float) Math.sin(Math.PI * j / 500.0) * h * 0.11f;
        float cx = w / 2, cy = h * 0.57f - lift;

        paint.setColor(0x33000000);
        c.drawOval(cx - r * 0.7f, h * 0.93f, cx + r * 0.7f, h * 0.98f, paint);
        paint.setColor(0xFFFF8A1E);
        c.drawOval(cx - r * (1 + breath), cy - r * (1 - breath),
                cx + r * (1 + breath), cy + r * (1 - breath), paint);

        float open = (now % 3500) < 160 ? 0.1f : 1f;
        float lookX, lookY;
        if (thinking) {
            lookX = (float) Math.cos(now / 150.0);
            lookY = (float) Math.sin(now / 150.0);
        } else {
            long step = (now / 2200) % 4;
            lookX = step == 1 ? -0.7f : step == 3 ? 0.7f : 0;
            lookY = 0;
        }
        float eye = r * 0.36f;
        for (int side = -1; side <= 1; side += 2) {
            float ex = cx + side * r * 0.40f, ey = cy - r * 0.12f;
            paint.setColor(0xFFFFFFFF);
            c.drawOval(ex - eye, ey - eye * 1.15f * open, ex + eye, ey + eye * 1.15f * open, paint);
            if (open < 1) continue;
            float px = ex + lookX * eye * 0.35f, py = ey + lookY * eye * 0.35f;
            paint.setColor(0xFF2B1B12);
            c.drawCircle(px, py, eye * 0.48f, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(px + eye * 0.16f, py - eye * 0.18f, eye * 0.15f, paint);
        }
        postInvalidateDelayed(33);
    }
}
