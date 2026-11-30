package br.com.aurora;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

final class Waveform extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float level;

    Waveform(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        paint.setShader(new LinearGradient(0, 0, width, height,
            new int[]{Color.rgb(119, 111, 252), Color.rgb(224, 174, 255), Color.rgb(125, 208, 239)},
            null, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        level += (VoiceService.microphoneLevel - level) * 0.22f;
        float middle = getHeight() * 0.5f;
        int bars = 33;
        float stride = getWidth() * 0.94f / bars;
        float thickness = Math.max(1, stride * 0.50f);
        float phase = (android.os.SystemClock.uptimeMillis() % 2400) * (float) Math.PI / 1200;
        for (int i = 0; i < bars; i++) {
            float envelope = (float) Math.sin(Math.PI * (i + 1) / (bars + 1));
            float ripple = (float) (0.25 + 0.75 * Math.abs(Math.sin(phase * 2 + i * 0.44)));
            float halfHeight = Math.max(thickness / 2, middle * (0.055f + level * envelope * ripple * 0.85f));
            float left = getWidth() * 0.03f + i * stride;
            canvas.drawRoundRect(left, middle - halfHeight, left + thickness, middle + halfHeight,
                thickness / 2, thickness / 2, paint);
        }
        if (VoiceService.listeningToQuestion) postInvalidateDelayed(33);
    }
}
