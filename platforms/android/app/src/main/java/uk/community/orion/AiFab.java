package uk.community.orion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;

/** Small floating Orion button with "AI" in the middle. Shown only while an AI provider key is verified. */
final class AiFab extends View {
 private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Drawable logo;

 AiFab(Context context, Drawable logo) {
  super(context);
  this.logo = logo;
  setElevation(6 * context.getResources().getDisplayMetrics().density);
  setOutlineProvider(new ViewOutlineProvider() {
   @Override public void getOutline(View v, Outline outline) { outline.setOval(0, 0, v.getWidth(), v.getHeight()); }
  });
  setClickable(true);
  setContentDescription("Orion AI assistant. Tap to open, drag to move");
 }

 @Override protected void onDraw(Canvas canvas) {
  float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
  paint.setStyle(Paint.Style.FILL);
  paint.setColor(0xf01a2333);
  canvas.drawCircle(w / 2f, h / 2f, r, paint);
  if (logo != null) {
   int inset = Math.round(r * 0.14f);
   logo.setBounds(inset, inset, Math.round(w) - inset, Math.round(h) - inset);
   logo.draw(canvas);
  }
  paint.setColor(0xfff5faff);
  paint.setTextAlign(Paint.Align.CENTER);
  paint.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
  paint.setTextSize(r * 0.62f);
  canvas.drawText("AI", w / 2f, h / 2f - (paint.ascent() + paint.descent()) / 2f, paint);
 }
}
