package com.soundfunnel.app;

/** Private activity reached by the notification tap, providing a user-initiated start. */
public class BootConnectActivity extends android.app.Activity {
    private boolean handled;
    @Override protected void onResume(){
        super.onResume();if(handled)return;handled=true;
        PairingInfo info=BootReceiver.savedConnection(this);
        if(info!=null)try{startForegroundService(BootReceiver.connectionIntent(this,info));}
        catch(RuntimeException ex){android.widget.Toast.makeText(this,"앱에서 PC에 연결을 눌러 주세요.",android.widget.Toast.LENGTH_LONG).show();}
        getSystemService(android.app.NotificationManager.class).cancel(BootReceiver.NOTIFICATION_ID);
        startActivity(new android.content.Intent(this,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP|android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
