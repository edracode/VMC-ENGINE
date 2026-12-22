package id.vmc.engine;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.Collections;

final class BoardView extends View {
    interface Choice { void select(int square); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Choice choice;
    private final RectF area = new RectF();
    private Position position = new Position(Position.START, Collections.emptyList());
    private int selected = -1;
    private String arrow;
    private boolean flipped;

    BoardView(Context context, Choice choice) {
        super(context);
        this.choice = choice;
        setContentDescription("Papan catur. Gunakan input UCI sebagai alternatif kontrol.");
    }

    void state(Position position, int selected, String arrow) {
        this.position = position;
        this.selected = selected;
        this.arrow = arrow;
        invalidate();
    }

    void flip() { setFlipped(!flipped); }
    void setFlipped(boolean value) { flipped = value; invalidate(); }

    @Override protected void onMeasure(int width, int height) {
        int size = MeasureSpec.getSize(width);
        setMeasuredDimension(size, size);
    }

    @Override protected void onDraw(Canvas canvas) {
        float cell = getWidth() / 8f;
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        for (int i = 0; i < 64; i++) {
            int square = flipped ? 63 - i : i;
            float x = (i % 8) * cell, y = (i / 8) * cell;
            area.set(x, y, x + cell, y + cell);
            paint.setColor((i % 8 + i / 8) % 2 == 0 ? 0xffdceaf4 : 0xff547393);
            if (square == selected) paint.setColor(0xffe5ab53);
            canvas.drawRect(area, paint);
            paint.setColor(0xff40303a);
            paint.setTextSize(cell * .19f);
            paint.setTextAlign(Paint.Align.LEFT);
            if (i % 8 == 0) canvas.drawText(Position.name(square).substring(1), x+2, y+paint.getTextSize(), paint);
            if (i / 8 == 7) canvas.drawText(Position.name(square).substring(0,1), x + cell * .81f, y+cell-2, paint);
            char piece = position.board[square];
            if (piece != 0) {
                int index = "KQRBNPkqrbnp".indexOf(piece);
                String symbol = new String(Character.toChars(0x2654 + index));
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(cell * .78f);
                float baseline = y + cell / 2 - (paint.ascent() + paint.descent()) / 2;
                if (Character.isUpperCase(piece)) {
                    paint.setColor(0xff281d25);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(cell * .036f);
                    canvas.drawText(symbol, x + cell/2, baseline, paint);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xfffffcf6);
                } else paint.setColor(0xff231a23);
                canvas.drawText(symbol, x + cell/2, baseline, paint);
            }
            if (selected >= 0) {
                String prefix = Position.name(selected) + Position.name(square);
                if (position.legal.stream().anyMatch(move -> move.startsWith(prefix))) {
                    paint.setColor(0x8834704e);
                    canvas.drawCircle(x + cell/2, y + cell/2, cell*.13f, paint);
                }
            }
        }
        if (arrow != null) drawArrow(canvas, cell);
    }

    private void drawArrow(Canvas canvas, float cell) {
        int from = Position.square(arrow), to = Position.square(arrow.substring(2));
        if (flipped) { from = 63 - from; to = 63 - to; }
        float x = (from%8 + .5f)*cell, y = (from/8 + .5f)*cell;
        float endX = (to%8 + .5f)*cell, endY = (to/8 + .5f)*cell;
        float length = (float)Math.hypot(endX-x, endY-y);
        float dx = (endX-x)/length, dy = (endY-y)/length;
        float neckX = endX-dx*cell*.31f, neckY = endY-dy*cell*.31f;
        paint.setColor(0xf0007257);
        paint.setStrokeWidth(cell*.13f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(x,y,neckX,neckY,paint);
        Path tip = new Path();
        tip.moveTo(endX,endY);
        tip.lineTo(neckX-dy*cell*.15f, neckY+dx*cell*.15f);
        tip.lineTo(neckX+dy*cell*.15f, neckY-dx*cell*.15f);
        tip.close();
        canvas.drawPath(tip,paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            int x = (int)(event.getX()*8/getWidth()), y = (int)(event.getY()*8/getHeight());
            if (x >= 0 && x < 8 && y >= 0 && y < 8) choice.select(flipped ? 63 - y*8 - x : y*8+x);
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }
}
