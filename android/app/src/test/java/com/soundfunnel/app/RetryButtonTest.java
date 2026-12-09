package com.soundfunnel.app;

import android.view.*;
import android.widget.Button;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class RetryButtonTest {
    private Button find(View view,String text) {
        if(view instanceof Button && text.contentEquals(((Button)view).getText())) return (Button)view;
        if(view instanceof ViewGroup) for(int i=0;i<((ViewGroup)view).getChildCount();i++) {
            Button result=find(((ViewGroup)view).getChildAt(i),text);if(result!=null)return result;
        }
        return null;
    }
    @Test public void retryReplacesQrWhileWaitingAndSendsImmediateRetryAction() {
        ReceiverService.active=true;ReceiverService.connected=false;
        var controller=Robolectric.buildActivity(MainActivity.class).create().start().resume();
        try {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Button retry=find(controller.get().getWindow().getDecorView(),"지금 재시도");
            assertNotNull(retry);assertTrue(retry.isEnabled());retry.performClick();
            assertEquals("retry",Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService().getAction());
            ReceiverService.active=false;
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500));
            assertNotNull(find(controller.get().getWindow().getDecorView(),"QR 스캔으로 바로 연결"));
        } finally {controller.pause().stop().destroy();ReceiverService.active=false;ReceiverService.connected=false;}
    }
}
