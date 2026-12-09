package com.soundfunnel.app;

import android.app.*;
import android.content.*;
import android.os.Build;

/** Resume after credential storage is unlocked; respect Android 15's boot media restriction. */
public class BootReceiver extends BroadcastReceiver {
    static final int NOTIFICATION_ID = 2;
    static PairingInfo savedConnection(Context context) {
        var prefs=context.getSharedPreferences("settings",Context.MODE_PRIVATE);
        if(!prefs.getBoolean("connectAfterBoot",true)) return null;
        try{return new PairingInfo(prefs.getString("host",""),prefs.getString("code",""));}
        catch(Exception invalid){return null;}
    }
    @Override public void onReceive(Context context,Intent intent) {
        if(!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()))return;
        PairingInfo info=savedConnection(context);if(info==null)return;
        if(Build.VERSION.SDK_INT>=35){notifyToResume(context);return;}
        try{context.startForegroundService(connectionIntent(context,info));}
        catch(RuntimeException restricted){notifyToResume(context);}
    }
    static Intent connectionIntent(Context context,PairingInfo info){
        return new Intent(context,ReceiverService.class).putExtra("host",info.host).putExtra("code",info.code);
    }
    static void notifyToResume(Context context){
        NotificationManager notifications=context.getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("boot-connect","재부팅 후 PC 연결",NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent resume=PendingIntent.getActivity(context,2,new Intent(context,BootConnectActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        notifications.notify(NOTIFICATION_ID,new Notification.Builder(context,"boot-connect")
            .setSmallIcon(R.drawable.ic_soundfunnel_notification).setContentTitle("저장한 PC에 다시 연결")
            .setContentText("여기를 누르면 SoundFunnel 수신을 다시 시작합니다.")
            .setContentIntent(resume).setAutoCancel(true).build());
    }
}
