package mg.afreebot.admin;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Formes graphiques "gamer" (meme style qu'AfreeBot) : rectangle a coins coupes. */
final class GxViews {

    private GxViews() { }

    /** Rectangle a coins coupes en diagonale (haut-gauche et bas-droit), fond uni ou degrade, contour facultatif. */
    static final class CutDrawable extends Drawable {
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int fillColor;
        private final int fillEnd;
        private final int fillA;
        private final int strokeA;
        private final float strokeW;
        private final float cut;
        private int alpha = 255;

        CutDrawable(int fill, int fillEnd, int stroke, float strokeW, float cut) {
            this.fillColor = fill;
            this.fillEnd = fillEnd;
            this.fillA = Color.alpha(fill);
            this.strokeA = Color.alpha(stroke);
            this.strokeW = strokeW;
            this.cut = cut;
            fillP.setStyle(Paint.Style.FILL);
            fillP.setColor(fill);
            strokeP.setStyle(Paint.Style.STROKE);
            strokeP.setStrokeWidth(strokeW);
            strokeP.setStrokeJoin(Paint.Join.MITER);
            strokeP.setColor(stroke);
        }

        private void applyAlpha() {
            fillP.setAlpha(fillA * alpha / 255);
            strokeP.setAlpha(strokeA * alpha / 255);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            float h = strokeW / 2f;
            float l = b.left + h;
            float t = b.top + h;
            float r = b.right - h;
            float bt = b.bottom - h;
            float k = Math.max(0f, Math.min(cut, Math.min(r - l, bt - t) / 2f));
            path.reset();
            path.moveTo(l + k, t);
            path.lineTo(r, t);
            path.lineTo(r, bt - k);
            path.lineTo(r - k, bt);
            path.lineTo(l, bt);
            path.lineTo(l, t + k);
            path.close();
            if (fillEnd != fillColor) {
                fillP.setShader(new LinearGradient(b.left, 0f, b.right, 0f, fillColor, fillEnd, Shader.TileMode.CLAMP));
            } else {
                fillP.setShader(null);
            }
            applyAlpha();
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.drawPath(path, fillP);
            if (strokeW > 0f) canvas.drawPath(path, strokeP);
        }

        @Override
        public void setAlpha(int a) {
            alpha = a;
            applyAlpha();
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            fillP.setColorFilter(cf);
            strokeP.setColorFilter(cf);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
