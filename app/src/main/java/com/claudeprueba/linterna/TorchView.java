package com.claudeprueba.linterna;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.Consumer;

/** Dibuja la linterna y esconde el teclado arriba, donde salen las rayitas de luz. */
class TorchView extends View {
    private static final float KEYPAD = 0.42f;
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", ""};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path();
    private final Consumer<String> onKey;
    private boolean on;

    TorchView(Context context, Consumer<String> onKey) {
        super(context);
        this.onKey = onKey;
        paint.setColor(0xFFECECEC);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);

        body.moveTo(220, 342);
        body.lineTo(356, 342);
        body.quadTo(383, 342, 383, 369);
        body.lineTo(383, 420);
        body.cubicTo(383, 448, 345, 460, 345, 492);
        body.lineTo(345, 656);
        body.quadTo(345, 681, 320, 681);
        body.lineTo(256, 681);
        body.quadTo(231, 681, 231, 656);
        body.lineTo(231, 492);
        body.cubicTo(231, 460, 193, 448, 193, 420);
        body.lineTo(193, 369);
        body.quadTo(193, 342, 220, 342);
        body.close();
    }

    void setOn(boolean value) {
        on = value;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float unit = 0.667f * getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.translate(getWidth() / 2f - 288 * unit, getHeight() * KEYPAD - 325 * unit);
        canvas.scale(unit, unit);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(33);
        canvas.drawPath(body, paint);
        canvas.drawLine(193, 399, 383, 399, paint);

        if (on) {
            paint.setStrokeWidth(22);
            canvas.drawLine(118, 255, 169, 302, paint);
            canvas.drawLine(195, 203, 223, 264, paint);
            canvas.drawLine(288, 184, 288, 251, paint);
            canvas.drawLine(381, 203, 353, 264, paint);
            canvas.drawLine(458, 255, 407, 302, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(288, 549, 27, paint);
        canvas.restore();

        // Guia secreta: un pixel tenue en el centro del 1, 3, 7 y 9
        paint.setColor(0xFF3E3E3E);
        float cellW = getWidth() / 3f, cellH = getHeight() * KEYPAD / 4f;
        for (int i = 0; i < KEYS.length; i++) {
            if (i != 0 && i != 2 && i != 6 && i != 8) continue;
            int x = (int) ((i % 3 + 0.5f) * cellW);
            int y = (int) ((i / 3 + 0.5f) * cellH);
            canvas.drawRect(x, y, x + 1, y + 1, paint);
        }
        paint.setColor(0xFFECECEC);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN
                && event.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN) return true;
        int i = event.getActionIndex();
        float keypad = getHeight() * KEYPAD;
        float y = event.getY(i);
        if (y < 0 || y >= keypad) return true;
        int col = Math.min(2, (int) (event.getX(i) * 3 / getWidth()));
        int row = (int) (y * 4 / keypad);
        String key = KEYS[row * 3 + col];
        if (!key.isEmpty()) onKey.accept(key);
        return true;
    }
}
