package com.soundfunnel.app;

import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;

public class AppInstallReceiver extends BroadcastReceiver {
    static final String ACTION = "com.soundfunnel.app.APP_INSTALL_RESULT";
    @Override public void onReceive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction())) return;
        AppUpdate update = AppUpdate.get(context);
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class) : legacy(intent);
            try {
                if (confirm == null) throw new IllegalStateException();
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                update.status = "Android 설치 확인을 완료하세요.";
            } catch (RuntimeException ex) {
                int id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
                if (id >= 0) try { context.getPackageManager().getPackageInstaller().abandonSession(id); } catch (RuntimeException ignored) { }
                update.finish("설치 확인 화면을 열지 못했습니다. 앱에서 다시 시도하세요.");
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            update.apk = null; update.release = null; update.finish("업데이트 완료 · PC에 다시 연결하세요.");
        } else update.finish(status == PackageInstaller.STATUS_FAILURE_ABORTED ? "설치를 취소했습니다." : "설치 실패 · 설치 권한과 저장 공간을 확인하세요.");
    }
    @SuppressWarnings("deprecation") private static Intent legacy(Intent intent) { return intent.getParcelableExtra(Intent.EXTRA_INTENT); }
}
