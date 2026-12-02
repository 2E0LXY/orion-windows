package uk.community.orion;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A short message with one action (usually Undo) that sits in a FrameLayout inside a dialog and clears itself. */
final class UndoBar {
 private UndoBar(){}
 static final long VISIBLE_MS=8000;
 static void show(Activity a,FrameLayout host,String message,String action,Runnable onAction){
  View old=host.findViewWithTag("orion-undo");if(old!=null)host.removeView(old);
  float d=a.getResources().getDisplayMetrics().density;
  LinearLayout bar=new LinearLayout(a);bar.setTag("orion-undo");bar.setOrientation(LinearLayout.HORIZONTAL);bar.setGravity(Gravity.CENTER_VERTICAL);
  GradientDrawable bg=new GradientDrawable();bg.setColor(Theme.panel);bg.setCornerRadius(10*d);bar.setBackground(bg);
  bar.setPadding(Math.round(14*d),Math.round(4*d),Math.round(6*d),Math.round(4*d));
  bar.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  TextView text=new TextView(a);text.setText(message);text.setTextColor(Theme.text);text.setTextSize(15);
  bar.addView(text,new LinearLayout.LayoutParams(0,-2,1));
  Button act=new Button(a);act.setText(action);act.setAllCaps(false);act.setTextColor(Theme.accent);act.setBackgroundColor(0);act.setMinHeight(Math.round(48*d));act.setMinWidth(Math.round(64*d));
  act.setContentDescription(action+": "+message);
  Runnable expire=()->host.removeView(bar);
  act.setOnClickListener(v->{host.removeCallbacks(expire);host.removeView(bar);onAction.run();});
  bar.addView(act);
  FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2);lp.setMargins(Math.round(8*d),Math.round(4*d),Math.round(8*d),Math.round(8*d));
  host.addView(bar,lp);host.postDelayed(expire,VISIBLE_MS);
  bar.announceForAccessibility(message+". "+action+" available");
 }
}
