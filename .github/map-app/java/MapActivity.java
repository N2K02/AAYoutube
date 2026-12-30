package com.example.standinmap;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

/** Made-up streets that move under an arrow, with a turn on top, as a navigation app shows them. */
public class MapActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(new MapView(this));
    }

    static class MapView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        MapView(Context c) { super(c); }

        private void road(Canvas c, float width, int color, float x1, float y1, float x2, float y2) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(width); p.setColor(color);
            c.drawLine(x1, y1, x2, y2, p);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), u = w / 100f;
            float move = (System.currentTimeMillis() % 20000) / 20000f * h * 1.2f;
            c.drawColor(Color.rgb(233, 238, 229));
            p.setStyle(Paint.Style.FILL);
            for (int i = -3; i < 6; i++) {
                float y = i * h * 0.3f + move;
                p.setColor(Color.rgb(190, 224, 184)); c.drawRoundRect(u * 62, y, u * 95, y + h * 0.13f, u * 3, u * 3, p);
                p.setColor(Color.rgb(216, 219, 223)); c.drawRoundRect(u * 8, y + h * 0.05f, u * 36, y + h * 0.2f, u * 2, u * 2, p);
            }
            for (int i = -3; i < 6; i++) {
                float y = i * h * 0.3f + move + h * 0.24f;
                road(c, u * 5, Color.WHITE, -u * 5, y, w + u * 5, y - u * 12);
            }
            road(c, u * 12, Color.WHITE, u * 50, -u * 5, u * 50, h + u * 5);
            road(c, u * 7, Color.rgb(26, 115, 232), u * 50, h * 0.32f, u * 50, h * 0.7f);
            road(c, u * 7, Color.rgb(26, 115, 232), u * 50, h * 0.32f, -u * 5, h * 0.37f);
            Path arrow = new Path();
            float y = h * 0.7f;
            arrow.moveTo(u * 50, y - u * 8); arrow.lineTo(u * 57, y + u * 7); arrow.lineTo(u * 50, y + u * 3); arrow.lineTo(u * 43, y + u * 7); arrow.close();
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); c.drawCircle(u * 50, y, u * 12, p);
            p.setColor(Color.rgb(26, 115, 232)); c.drawPath(arrow, p);
            p.setColor(Color.rgb(0, 121, 97)); c.drawRoundRect(u * 3, h * 0.05f, u * 97, h * 0.05f + u * 26, u * 5, u * 5, p);
            p.setColor(Color.WHITE); p.setTextSize(u * 11); p.setFakeBoldText(true);
            c.drawText("250 m", u * 28, h * 0.05f + u * 12, p);
            p.setTextSize(u * 7); p.setFakeBoldText(false); c.drawText("Turn left, Example Road", u * 28, h * 0.05f + u * 21, p);
            Path turn = new Path(); float t = h * 0.05f + u * 13;
            turn.moveTo(u * 19, t + u * 8); turn.lineTo(u * 19, t - u * 3); turn.lineTo(u * 9, t - u * 3);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u * 2.6f); c.drawPath(turn, p);
            c.drawLine(u * 9, t - u * 3, u * 13, t - u * 7, p); c.drawLine(u * 9, t - u * 3, u * 13, t + u, p);
            postInvalidateDelayed(33);
        }
    }
}
