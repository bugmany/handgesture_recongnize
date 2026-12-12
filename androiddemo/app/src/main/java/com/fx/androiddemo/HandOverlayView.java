package com.fx.androiddemo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws hand skeletons and gesture labels on top of the camera preview.
 * Landmark coordinates are normalized to the upright (rotated + mirrored)
 * analysis frame; the view maps them with the same FILL_CENTER scaling that
 * PreviewView uses.
 */
public final class HandOverlayView extends View {
    private static final int[][] CONNECTIONS = {
            {0, 1}, {0, 5}, {9, 13}, {13, 17}, {5, 9}, {0, 17}, {1, 2},
            {2, 3}, {3, 4}, {5, 6}, {6, 7}, {7, 8}, {9, 10}, {10, 11},
            {11, 12}, {13, 14}, {14, 15}, {15, 16}, {17, 18}, {18, 19}, {19, 20},
    };

    private static final float LABEL_LINE_HEIGHT = 46f;

    private final Paint linePaint = new Paint();
    private final Paint pointPaint = new Paint();
    private final Paint textPaint = new Paint();
    private List<HandGestureEngine.Hand> hands = new ArrayList<>();
    private int imageWidth = 0;
    private int imageHeight = 0;

    public HandOverlayView(Context context) {
        this(context, null);
    }

    public HandOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        linePaint.setColor(Color.GREEN);
        linePaint.setStrokeWidth(4f);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setAntiAlias(true);

        pointPaint.setColor(Color.RED);
        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setAntiAlias(true);

        textPaint.setColor(Color.YELLOW);
        textPaint.setTextSize(42f);
        textPaint.setAntiAlias(true);
        textPaint.setShadowLayer(4f, 2f, 2f, Color.BLACK);
    }

    public void setResults(List<HandGestureEngine.Hand> hands, int imageWidth, int imageHeight) {
        this.hands = hands;
        this.imageWidth = imageWidth;
        this.imageHeight = imageHeight;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (hands.isEmpty() || imageWidth <= 0 || imageHeight <= 0) {
            return;
        }
        final float scale = Math.max(getWidth() / (float) imageWidth,
                getHeight() / (float) imageHeight);
        final float dx = (getWidth() - imageWidth * scale) / 2f;
        final float dy = (getHeight() - imageHeight * scale) / 2f;

        for (HandGestureEngine.Hand hand : hands) {
            float[] lm = hand.landmarks;
            if (lm == null || lm.length < 63) {
                continue;
            }
            for (int[] connection : CONNECTIONS) {
                canvas.drawLine(pointX(lm, connection[0], scale, dx),
                        pointY(lm, connection[0], scale, dy),
                        pointX(lm, connection[1], scale, dx),
                        pointY(lm, connection[1], scale, dy),
                        linePaint);
            }
            for (int i = 0; i < 21; i++) {
                canvas.drawCircle(pointX(lm, i, scale, dx), pointY(lm, i, scale, dy),
                        8f, pointPaint);
            }
            String[] lines = {
                    "hand: " + hand.handLabel(),
                    "fingers: " + hand.fingerCount,
                    "gesture: " + hand.gestureLabel(),
                    "move: " + hand.motionLabel(),
            };
            float labelX = pointX(lm, 0, scale, dx) + 30f;
            float labelY = pointY(lm, 0, scale, dy) - 30f - (lines.length - 1) * LABEL_LINE_HEIGHT;
            for (String line : lines) {
                canvas.drawText(line, labelX, labelY, textPaint);
                labelY += LABEL_LINE_HEIGHT;
            }
        }
    }

    private float pointX(float[] landmarks, int index, float scale, float dx) {
        return dx + landmarks[3 * index] * imageWidth * scale;
    }

    private float pointY(float[] landmarks, int index, float scale, float dy) {
        return dy + landmarks[3 * index + 1] * imageHeight * scale;
    }
}
