package com.soundfunnel.app;

import android.app.Service;
import android.content.Intent;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class ReceiverLifecycleTest {
    public static class TestReceiver extends ReceiverService {
        String startedHost;
        @Override protected void startReceiver(String host,String code){startedHost=host;}
    }
    @Before public void clear(){RuntimeEnvironment.getApplication().getSharedPreferences("settings",0).edit().clear().commit();ReceiverService.active=false;}
    @Test public void taskRemovalKeepsForegroundReceiverAndExplicitStopClearsIntent(){
        var controller=Robolectric.buildService(TestReceiver.class).create();TestReceiver service=controller.get();
        assertEquals(Service.START_STICKY,service.onStartCommand(new Intent().putExtra("host","192.168.1.20").putExtra("code","A1B2C3D4"),0,1));
        service.onTaskRemoved(new Intent());assertTrue(ReceiverService.active);
        assertTrue(service.getSharedPreferences("settings",0).getBoolean("keepReceiving",false));
        assertEquals(Service.START_NOT_STICKY,service.onStartCommand(new Intent().setAction("stop"),0,2));
        assertFalse(service.getSharedPreferences("settings",0).getBoolean("keepReceiving",true));controller.destroy();
    }
    @Test public void systemRestartRestoresSavedConnectionOnlyWhenRequested(){
        var prefs=RuntimeEnvironment.getApplication().getSharedPreferences("settings",0);
        prefs.edit().putBoolean("keepReceiving",true).putString("host","192.168.1.20").putString("code","A1B2C3D4").commit();
        var controller=Robolectric.buildService(TestReceiver.class).create();
        assertEquals(Service.START_STICKY,controller.get().onStartCommand(null,0,1));
        assertEquals("192.168.1.20",controller.get().startedHost);controller.destroy();
        prefs.edit().putBoolean("keepReceiving",false).commit();
        var stopped=Robolectric.buildService(TestReceiver.class).create();
        assertEquals(Service.START_NOT_STICKY,stopped.get().onStartCommand(null,0,1));assertNull(stopped.get().startedHost);stopped.destroy();
    }
}
