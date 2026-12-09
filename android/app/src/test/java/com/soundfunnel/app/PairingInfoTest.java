package com.soundfunnel.app;

import org.junit.Test;
import static org.junit.Assert.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=28)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
public class PairingInfoTest {
    @Test public void decodesQrRenderedByWindowsSender() throws Exception {
        try(var input=getClass().getResourceAsStream("/pairing-qr.png")) {
            assertNotNull(input);
            var image=android.graphics.BitmapFactory.decodeStream(input);
            int width=image.getWidth(),height=image.getHeight();
            int[] pixels=new int[width*height];image.getPixels(pixels,0,width,0,0,width,height);
            var source=new com.google.zxing.RGBLuminanceSource(width,height,pixels);
            String value=new com.google.zxing.MultiFormatReader().decode(new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(source))).getText();
            assertEquals(VALID,value);assertEquals("192.168.1.20",PairingInfo.parse(value).host);
        }
    }
    private static final String VALID="soundfunnel://connect?v=1&host=192.168.1.20&port=45781&code=A1B2C3D4";
    @Test public void acceptsSenderQr() throws Exception {
        PairingInfo info=PairingInfo.parse(VALID);assertEquals("192.168.1.20",info.host);assertEquals("A1B2C3D4",info.code);
    }
    @Test public void rejectsOtherLinksAndMalformedPayloads() {
        for(String value:new String[]{"https://example.com",VALID+"&host=10.0.0.1",VALID+"#ignored",VALID.replace("v=1","v=2"),VALID.replace("45781","80"),VALID.replace("192.168.1.20","127.0.0.1"),VALID.replace("192.168.1.20","999.2.3.4"),VALID.replace("A1B2C3D4","bad"),VALID.replace("connect?","connect/path?")})
            assertThrows(Exception.class,()->PairingInfo.parse(value));
    }
}
