
package com.soundfunnel.app;

import android.os.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import com.journeyapps.barcodescanner.*;

public class MainActivity extends ComponentActivity {
    private static final int BG=0xFFFFF9F2, CARD=0xFFFFFFFF, TEXT=0xFF151E29, SUB=0xFF70645A, ACCENT=0xFFFF7900, INK=0xFFA84700, LINE=0xFFEADFD2, SOFT=0xFFFFEBD9;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status, headline, connectionInfo, updateStatus, volumeValue;
    private Button connect, scan, updateButton;
    private EditText host, code;
    private LinearLayout manual;
    private WaveView wave;
    private AppUpdate update;
    private SharedPreferences prefs;
    private boolean waitingInstallPermission;
    private final ActivityResultLauncher<ScanOptions> scanner = registerForActivityResult(new ScanContract(), result -> {
        if (result.getContents() == null) return;
        try {
            PairingInfo info = PairingInfo.parse(result.getContents());
            host.setText(info.host); code.setText(info.code); connectToPc();
        } catch (Exception ex) { Toast.makeText(this, "SoundFunnel PC 송신기에 표시된 QR을 스캔하세요.", Toast.LENGTH_LONG).show(); }
    });
    private final Runnable refresh = new Runnable() { public void run() {
        boolean active = ReceiverService.active;
        boolean receiving = ReceiverService.connected;
        if (active) {
            String savedHost = prefs.getString("host", "");
            if (!savedHost.equals(host.getText().toString())) host.setText(savedHost);
        }
        status.setText(receiving ? "●  소리를 받고 있어요" : active ? "●  연결 중" : "●  연결 준비");
        headline.setText(receiving ? "모든 소리를, 한곳에서." : active ? "PC를 찾고 있어요." : "소리를 한곳으로.");
        connectionInfo.setText(active ? ReceiverService.status : "같은 Wi-Fi의 PC와 연결하세요.\n이 기기로 PC 소리를 받아 함께 들어요.");
        connect.setText(active ? "연결 해제" : "저장한 PC에 연결");
        connect.setEnabled(active || PairingInfo.validAddress(host.getText().toString().trim()));
        scan.setText(active && !receiving ? "지금 재시도" : "QR 스캔으로 바로 연결");
        scan.setEnabled(!receiving); host.setEnabled(!active); code.setEnabled(!active);
        scan.setAlpha(receiving ? 0.45f : 1f); connect.setAlpha(connect.isEnabled() ? 1f : 0.45f);
        wave.playing = receiving && !prefs.getBoolean("mute", false); wave.invalidate();
        updateStatus.setText(update.status);
        updateButton.setEnabled(!update.busy);
        boolean same = update.matches(host.getText().toString().trim(), key());
        updateButton.setText(update.busy ? "진행 중…" : same && update.apk != null ? "업데이트 설치" : same && update.release != null ? "새 버전 다운로드" : "업데이트 확인");
        handler.postDelayed(this, 500);
    }};
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if(Build.VERSION.SDK_INT>=27){getWindow().setNavigationBarColor(BG);getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        prefs=getSharedPreferences("settings", MODE_PRIVATE); update=AppUpdate.get(this);
        waitingInstallPermission=saved!=null && saved.getBoolean("installPermission");
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        LinearLayout page=column(); page.setPadding(dp(22),dp(24),dp(22),dp(30)); scroll.addView(page); setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view,insets)-> {
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom()); return insets;
        });
        TextView brand=text(page,"SoundFunnel",25,TEXT); brand.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        android.graphics.drawable.Drawable logo=getDrawable(R.drawable.ic_soundfunnel_mark);
        logo.setBounds(0,0,dp(36),dp(36)); brand.setCompoundDrawables(logo,null,null,null); brand.setCompoundDrawablePadding(dp(10));
        text(page,"ALL YOUR SOUND. ONE PLACE.",10,SUB).setLetterSpacing(0.16f);
        text(page,"RECEIVER  /  수신기",11,INK).setLetterSpacing(0.08f);
        gap(page,22);
        LinearLayout hero=card(page); hero.setBackground(shape(SOFT,24));
        status=text(hero,"●  연결 준비",12,INK); status.setLetterSpacing(0.02f);
        gap(hero,12); headline=text(hero,"소리를 한곳으로.",26,TEXT); headline.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        wave=new WaveView(); hero.addView(wave,new LinearLayout.LayoutParams(-1,dp(66)));
        connectionInfo=text(hero,"같은 Wi-Fi의 PC와 연결하세요.\n이 기기로 PC 소리를 받아 함께 들어요.",14,SUB);
        gap(hero,18);
        scan=button(hero,"QR 스캔으로 바로 연결",true);
        scan.setOnClickListener(v -> {
            if (ReceiverService.active) {
                if (!ReceiverService.connected) startService(new Intent(this,ReceiverService.class).setAction("retry"));
                return;
            }
            scanner.launch(new ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setCaptureActivity(ScanActivity.class).setOrientationLocked(false).setBeepEnabled(false)
            .setPrompt("PC 송신기의 QR 코드를 화면 안에 맞춰 주세요"));
        });
        gap(hero,8); connect=button(hero,"저장한 PC에 연결",false);
        connect.setOnClickListener(v -> { if(ReceiverService.active) ReceiverService.disconnect(this); else connectToPc(); });
        Button expand=button(hero,"주소로 직접 연결  ›",false); expand.setBackgroundColor(Color.TRANSPARENT); expand.setTextColor(SUB);
        manual=column(); manual.setVisibility(View.GONE); hero.addView(manual);
        host=input(manual,"PC 주소 · 192.168.0.10",saved==null ? prefs.getString("host","") : saved.getString("draftHost",""));
        host.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        code=input(manual,"8자리 연결 코드",saved==null ? prefs.getString("code","") : saved.getString("draftCode",""));
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.AllCaps(),new android.text.InputFilter.LengthFilter(8)});
        Button manualConnect=button(manual,"이 주소로 연결",false); manualConnect.setOnClickListener(v->connectToPc());
        expand.setOnClickListener(v->manual.setVisibility(manual.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE));
        if(saved!=null && saved.getBoolean("manual")) manual.setVisibility(View.VISIBLE);

        gap(page,16); LinearLayout audio=card(page);
        LinearLayout volumeRow=new LinearLayout(this); volumeRow.setGravity(Gravity.CENTER_VERTICAL); audio.addView(volumeRow);
        TextView label=new TextView(this); label.setText("PC 소리"); label.setTextSize(18); label.setTextColor(TEXT); label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        volumeRow.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        volumeValue=new TextView(this); volumeValue.setTextSize(26); volumeValue.setTextColor(INK); volumeRow.addView(volumeValue);
        int initial=prefs.getInt("volume",80); volumeValue.setText(initial+"%");
        SeekBar volume=new SeekBar(this); volume.setMax(100); volume.setProgress(initial); volume.setContentDescription("PC 소리 음량");
        volume.setProgressTintList(ColorStateList.valueOf(ACCENT)); volume.setThumbTintList(ColorStateList.valueOf(ACCENT));
        audio.addView(volume,new LinearLayout.LayoutParams(-1,dp(54)));
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){prefs.edit().putInt("volume",value).apply();volumeValue.setText(value+"%");}
            public void onStartTrackingTouch(SeekBar bar){} public void onStopTrackingTouch(SeekBar bar){}
        });
        Switch mute=new Switch(this); mute.setText("PC 소리만 음소거"); mute.setTextColor(TEXT); mute.setTextSize(15); mute.setMinimumHeight(dp(48)); mute.setChecked(prefs.getBoolean("mute",false)); tintSwitch(mute);
        audio.addView(mute); mute.setOnCheckedChangeListener((button,checked)->prefs.edit().putBoolean("mute",checked).apply());
        text(audio,"연결한 PC의 소리만 조절합니다.",12,SUB);

        gap(page,16); LinearLayout background=card(page);
        text(background,"화면을 닫아도, 계속 재생",17,TEXT).setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        text(background,"최근 앱에서 지워도 수신은 계속돼요.\n종료하려면 앱이나 알림에서 연결을 해제하세요.",13,SUB);
        text(background,"PC 주소가 바뀌면 같은 네트워크에서 자동으로 찾아요.",12,SUB);
        Switch boot=new Switch(this);boot.setText("재부팅 후 PC 연결 복구");boot.setTextColor(TEXT);boot.setTextSize(14);boot.setMinimumHeight(dp(52));boot.setChecked(prefs.getBoolean("connectAfterBoot",true));tintSwitch(boot);background.addView(boot);
        boot.setOnCheckedChangeListener((button,checked)->{
            prefs.edit().putBoolean("connectAfterBoot",checked).apply();
            if(!checked)getSystemService(android.app.NotificationManager.class).cancel(BootReceiver.NOTIFICATION_ID);
        });
        text(background,Build.VERSION.SDK_INT>=35 ? "재부팅 후 연결 알림을 한 번 누르면 재개돼요.\nAndroid 15 이상에서는 알림 허용이 필요합니다." : "재부팅 후 첫 잠금 해제 시 저장한 PC에 자동 연결해요.",12,SUB);
        Button battery=button(background,"백그라운드 실행 설정  ›",false); battery.setTextColor(SUB);
        battery.setOnClickListener(v->{
            new android.app.AlertDialog.Builder(this).setTitle("백그라운드 실행 유지")
                .setMessage("앱 정보의 배터리 설정에서 ‘제한 없음’을 선택하면 절전으로 수신이 끊기는 것을 줄일 수 있습니다. Android의 강제 종료 뒤에는 앱을 다시 열어야 합니다.")
                .setNegativeButton("닫기",null).setPositiveButton("앱 설정 열기",(d,w)->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())))).show();
        });
        gap(page,16); LinearLayout updates=card(page);
        String version=""; try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){}
        text(updates,"앱 업데이트  ·  v"+version,16,TEXT);
        updateStatus=text(updates,update.status,12,SUB); gap(updates,8);
        updateButton=button(updates,"업데이트 확인",false);
        updateButton.setOnClickListener(v->{
            if(!update.matches(host.getText().toString().trim(),key())) checkUpdate();
            else if(update.apk!=null) installUpdate(); else if(update.release!=null) update.download(); else checkUpdate();
        });
        gap(page,18); TextView footer=text(page,"소리를 들을 이어폰을 이 기기에 연결하세요.",12,SUB); footer.setGravity(Gravity.CENTER);
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
    }
    private String key(){return code.getText().toString().trim().toUpperCase(java.util.Locale.ROOT);}
    private PairingInfo connection(){
        try{return new PairingInfo(host.getText().toString().trim(),key());}
        catch(Exception ex){manual.setVisibility(View.VISIBLE); if(!PairingInfo.validAddress(host.getText().toString().trim()))host.setError("PC 주소를 입력하세요");else code.setError("8자리 연결 코드를 입력하세요"); return null;}
    }
    private void connectToPc(){
        if(ReceiverService.active)return;
        PairingInfo info=connection(); if(info==null)return;
        prefs.edit().putString("host",info.host).putString("code",info.code).apply();
        startForegroundService(new Intent(this,ReceiverService.class).putExtra("host",info.host).putExtra("code",info.code));
    }
    private void checkUpdate(){
        PairingInfo info=null; try{info=new PairingInfo(host.getText().toString().trim(),key());}catch(Exception ignored){}
        update.check(info==null?null:info.host,info==null?null:info.code);
    }
    private void installUpdate(){
        if(update.apk==null || update.busy)return;
        if(!getPackageManager().canRequestPackageInstalls()){
            waitingInstallPermission=true;
            try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:"+getPackageName())));}
            catch(RuntimeException ex){waitingInstallPermission=false;update.finish("설치 출처 허용 화면을 열 수 없습니다.");}
        }else update.install();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putBoolean("installPermission",waitingInstallPermission);out.putString("draftHost",host.getText().toString());out.putString("draftCode",code.getText().toString());out.putBoolean("manual",manual.getVisibility()==View.VISIBLE);super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){super.onResume();handler.post(refresh);if(waitingInstallPermission){waitingInstallPermission=false;if(getPackageManager().canRequestPackageInstalls())installUpdate();else update.finish("설치하려면 이 앱의 ‘이 출처 허용’을 켜세요.");}}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private void gap(LinearLayout parent,int height){parent.addView(new View(this),new LinearLayout.LayoutParams(1,dp(height)));}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout card(LinearLayout parent){LinearLayout v=column();v.setPadding(dp(20),dp(20),dp(20),dp(20));GradientDrawable surface=shape(CARD,24);surface.setStroke(dp(1),LINE);v.setBackground(surface);parent.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;}
    private TextView text(LinearLayout parent,String value,int size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setLineSpacing(dp(4),1);v.setPadding(0,dp(3),0,dp(4));parent.addView(v);return v;}
    private Button button(LinearLayout parent,String value,boolean primary){Button b=new Button(this);b.setText(value);b.setTextSize(14);b.setAllCaps(false);b.setTextColor(TEXT);b.setBackgroundTintList(null);GradientDrawable fill=shape(primary?ACCENT:BG,14);if(!primary)fill.setStroke(dp(1),LINE);b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22151E29),fill,null));b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(50));p.topMargin=dp(6);parent.addView(b,p);return b;}
    private EditText input(LinearLayout parent,String hint,String value){EditText e=new EditText(this);e.setSingleLine();e.setTextColor(TEXT);e.setHintTextColor(SUB);e.setTextSize(14);e.setHint(hint);e.setText(value);e.setPadding(dp(14),dp(10),dp(14),dp(10));e.setBackground(shape(BG,12));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(52));p.topMargin=dp(8);parent.addView(e,p);return e;}
    private void tintSwitch(Switch control){
        int[][] states={new int[]{android.R.attr.state_checked},new int[]{}};
        control.setThumbTintList(new ColorStateList(states,new int[]{ACCENT,0xFFB0A69C}));
        control.setTrackTintList(new ColorStateList(states,new int[]{0xFFFFCEA3,LINE}));
    }
    private class WaveView extends View{
        boolean playing;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        WaveView(){super(MainActivity.this);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(dp(4));for(int i=0;i<31;i++){float x=getWidth()*(i+1)/32f;float height=dp(5)+(float)(Math.abs(Math.sin(i*0.71))*dp(28));paint.setColor(playing?ACCENT:0xFFD8B18D);canvas.drawLine(x,getHeight()/2f-height/2,x,getHeight()/2f+height/2,paint);}}
    }
}
