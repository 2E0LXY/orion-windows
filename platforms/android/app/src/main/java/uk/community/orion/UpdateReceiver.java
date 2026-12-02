package uk.community.orion;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Receives PackageInstaller results for the in-app updater. */
public final class UpdateReceiver extends BroadcastReceiver {
 static void notifyConfirm(Context c,Intent confirm){
  try{
   DownloadService.channel(c);
   android.app.NotificationManager nm=c.getSystemService(android.app.NotificationManager.class);
   android.app.PendingIntent pi=android.app.PendingIntent.getActivity(c,7102,confirm,android.app.PendingIntent.FLAG_IMMUTABLE|android.app.PendingIntent.FLAG_UPDATE_CURRENT);
   android.app.Notification.Builder b=Build.VERSION.SDK_INT>=26?new android.app.Notification.Builder(c,DownloadService.CHANNEL):new android.app.Notification.Builder(c);
   b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("OrionX update ready").setContentText("Tap to install").setContentIntent(pi).setAutoCancel(true);
   nm.notify(7102,b.build());
  }catch(Exception ignored){}
 }
 @SuppressWarnings("deprecation")
 @Override public void onReceive(Context context,Intent intent){
  int status=intent.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
  String message=intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
  if(status!=PackageInstaller.STATUS_PENDING_USER_ACTION)UpdateChecker.busy.set(false);
  if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
   Intent confirm=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra(Intent.EXTRA_INTENT,Intent.class):intent.getParcelableExtra(Intent.EXTRA_INTENT);
   if(confirm!=null){
    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    UpdateChecker.pendingConfirm=confirm;
    // The visible activity launches it (always allowed); a notification covers screen-off/background.
    UpdateChecker.status("Update ready · tap to install",true);
    notifyConfirm(context,confirm);
    UpdateChecker.Listener l=UpdateChecker.listener;
    if(l==null){try{context.startActivity(confirm);UpdateChecker.pendingConfirm=null;}catch(Exception ignored){}}
   }
   return;
  }
  UpdateChecker.pendingConfirm=null;try{context.getSystemService(android.app.NotificationManager.class).cancel(7102);}catch(Exception ignored){}
  if(status==PackageInstaller.STATUS_SUCCESS){UpdateChecker.status("Update installed",true);return;}
  if(status==PackageInstaller.STATUS_FAILURE_ABORTED){UpdateChecker.status("Install cancelled · tap to retry",true);return;}
  if(status==PackageInstaller.STATUS_FAILURE_CONFLICT||status==PackageInstaller.STATUS_FAILURE_INCOMPATIBLE){
   UpdateChecker.status("Update rejected: signed with a different key. Uninstall Orion once, then install the new APK (browser data is lost). "+(message==null?"":message),true);return;
  }
  UpdateChecker.status("Install failed: "+(message==null?"status "+status:message)+" · tap to retry",true);
 }
}
