package id.vmc.engine;

import android.content.Context;
import android.graphics.*;
import android.view.*;

final class CornersView extends View {
    interface Finish { void done(float[] corners); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] points = new float[8];
    private final Finish finish;
    private int count;

    CornersView(Context context, Finish finish) {
        super(context);
        this.finish = finish;
        setContentDescription("Pilih sudut papan");
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0x34000000);
        paint.setColor(0xfff02f5d);
        paint.setStrokeWidth(5);
        for (int i = 0; i < count; i++) {
            canvas.drawCircle(points[2*i], points[2*i+1], 9, paint);
            if (i > 0) canvas.drawLine(points[2*i-2], points[2*i-1], points[2*i], points[2*i+1], paint);
        }
        paint.setTextSize(18 * getResources().getDisplayMetrics().scaledDensity);
        String[] sides = {"kiri atas", "kanan atas", "kanan bawah", "kiri bawah"};
        if (count == 4) return;
        String label = "Ketuk sudut " + sides[count];
        float baseline = getHeight() * .86f;
        paint.setColor(0xff15151c);
        canvas.drawRect(0, baseline - paint.getTextSize() - 8, getWidth(), baseline + 10, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(label, 18, baseline, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && count < 4) {
            points[count*2] = event.getX();
            points[count*2+1] = event.getY();
            if (++count == 4) {
                if (valid(points)) finish.done(points.clone());
                else {
                    count = 0;
                    android.widget.Toast.makeText(getContext(), "Pilih empat sudut luar papan secara berurutan.",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            }
            invalidate();
            performClick();
        }
        return true;
    }

    private static boolean valid(float[] p) {
        for (int i = 0; i < 4; i++) {
            int a = 2*i, b = 2*((i+1)%4), c = 2*((i+2)%4);
            float abX = p[b]-p[a], abY = p[b+1]-p[a+1];
            float bcX = p[c]-p[b], bcY = p[c+1]-p[b+1];
            if (abX * bcY - abY * bcX < 1600) return false;
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }
}
