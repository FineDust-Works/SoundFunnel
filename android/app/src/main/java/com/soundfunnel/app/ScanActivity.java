package com.soundfunnel.app;

public class ScanActivity extends com.journeyapps.barcodescanner.CaptureActivity {
    @Override protected void onCreate(android.os.Bundle saved) {
        super.onCreate(saved);
        findViewById(android.R.id.content).setOnApplyWindowInsetsListener((view,insets)-> {
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
    }
}
