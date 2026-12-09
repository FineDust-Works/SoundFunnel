package com.soundfunnel.app;

import android.content.*;
import android.app.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class BootReceiverTest {
    private Context context;
    @Before public void setup(){context=RuntimeEnvironment.getApplication();context.getSharedPreferences("settings",0).edit().clear().putString("host","192.168.1.20").putString("code","A1B2C3D4").commit();}
    @Test public void olderAndroidStartsSavedConnectionAfterBoot(){
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_BOOT_COMPLETED));
        Intent started=shadowOf((Application)context).getNextStartedService();assertNotNull(started);
        assertEquals("192.168.1.20",started.getStringExtra("host"));assertEquals("A1B2C3D4",started.getStringExtra("code"));
    }
    @Test public void disabledOrMissingConnectionDoesNotStart(){
        context.getSharedPreferences("settings",0).edit().putBoolean("connectAfterBoot",false).commit();
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_BOOT_COMPLETED));assertNull(shadowOf((Application)context).getNextStartedService());
        context.getSharedPreferences("settings",0).edit().clear().commit();
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_BOOT_COMPLETED));assertNull(shadowOf((Application)context).getNextStartedService());
    }
    @Test public void ignoresUnrelatedBroadcast(){
        new BootReceiver().onReceive(context,new Intent("other.action"));assertNull(shadowOf((Application)context).getNextStartedService());
    }
    @Test @Config(sdk=35) public void android15PostsTapToResumeWithoutStartingMedia(){
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertNull(shadowOf((Application)context).getNextStartedService());
        Notification notification=shadowOf(context.getSystemService(NotificationManager.class)).getNotification(BootReceiver.NOTIFICATION_ID);
        assertNotNull(notification);assertNotNull(notification.contentIntent);
    }
    @Test @Config(sdk=35) public void notificationActivityStartsSavedConnection(){
        var activity=Robolectric.buildActivity(BootConnectActivity.class).create().start().resume();
        Intent started=shadowOf((Application)context).getNextStartedService();assertNotNull(started);
        assertEquals("192.168.1.20",started.getStringExtra("host"));activity.pause().stop().destroy();
    }
}
