package dev.vakdeveloper.camrecorder;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public final class AppUpdates extends Activity {
    private static final String ROOT="https://github.com/vakdevelop/CamRecorder/releases/download/";
    private static final AtomicBoolean busy=new AtomicBoolean();
    private static String tr(String ru,String en){ return UiLanguage.english()?en:ru; }
    private static void toast(Context c,String s){ Toast.makeText(c,s,Toast.LENGTH_LONG).show(); }
    private static PackageInfo current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES); }
        catch(PackageManager.NameNotFoundException e){ throw new IllegalStateException(e); }
    }
    static String version(Context c){ return current(c).versionName; }
    private static void fetch(String url,OutputStream out,int limit) throws IOException {
        HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setUseCaches(false);
        conn.setRequestProperty("User-Agent","CamRecorder-Android");
        try {
            if(conn.getResponseCode()==404) throw new FileNotFoundException("HTTP 404");
            if(conn.getResponseCode()!=200 || !"https".equals(conn.getURL().getProtocol()))
                throw new IOException("HTTP "+conn.getResponseCode());
            try(InputStream in=conn.getInputStream()){
                byte[] b=new byte[16384];
                for(int n;(n=in.read(b))!=-1;){
                    if((limit-=n)<0) throw new IOException("size");
                    out.write(b,0,n);
                }
            }
        } finally { conn.disconnect(); }
    }
    private static boolean alive(Activity a){return !a.isFinishing() && !a.isDestroyed();}
    static void check(MainActivity a,boolean manual){
        SharedPreferences p=a.getSharedPreferences("recorder",MODE_PRIVATE);
        boolean beta=p.getBoolean("beta",false);
        String branch=beta?"test":"main";
        String checked="lastCheck."+branch;
        long elapsed=System.currentTimeMillis()-p.getLong(checked,0);
        if(!manual && (!p.getBoolean("checkUpdates",true) || elapsed>=0 && elapsed<86400000)) return;
        if(!busy.compareAndSet(false,true)){
            if(manual) toast(a,tr("Проверка уже идёт","Already checking"));
            return;
        }
        if(manual) toast(a,tr("Проверка обновлений…","Checking for updates…"));
        new Thread(()->{
            try {
                if(Arrays.asList(a.getAssets().list("")).contains("camera2.txt")){
                    if(manual) a.runOnUiThread(()->toast(a,tr("Для Camera2 нет обновлений","No Camera2 updates")));
                    return;
                }
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                fetch("https://raw.githubusercontent.com/vakdevelop/CamRecorder/"+branch+"/releases/latest.json",out,32768);
                JSONObject info=new JSONObject(out.toString("UTF-8"));
                int code=info.getInt("versionCode");
                String name=info.getString("versionName");
                if(!name.matches("[0-9]+[.][0-9]+[.][0-9]+"+(beta?"(-beta[.][0-9]+)?":""))) throw new IOException("version");
                String url=info.getString("apkUrl");
                String hash=info.getString("sha256");
                if(!(ROOT+"v"+name+"/CamRecorder-"+name+".apk").equals(url) ||
                        !hash.matches("[a-fA-F0-9]{64}")) throw new IOException("Invalid release metadata");
                String notes=info.getJSONObject("changelog").getString(UiLanguage.english()?"en":"ru");
                p.edit().putLong(checked,System.currentTimeMillis()).apply();
                a.runOnUiThread(()->{
                    if(!alive(a) || !a.foreground || beta!=p.getBoolean("beta",false) || !manual && !p.getBoolean("checkUpdates",true)) return;
                    PackageInfo installed=current(a);
                    if(!UpdatePolicy.accepts(installed.getLongVersionCode(),installed.versionName,code,name,beta)){
                        if(manual) toast(a,code<installed.getLongVersionCode()?
                            tr("Установлена более новая сборка. Дождитесь следующего выпуска.","Installed build is newer. Wait for the next release."):
                            tr("Обновлений нет","Up to date"));
                        return;
                    }
                    if(!manual && name.equals(p.getString("skippedVersion."+branch,""))) return;
                    new RecorderDialogBuilder(a).setTitle("CamRecorder "+version(a)+" → "+name)
                        .setMessage(notes).setPositiveButton(tr("Обновить","Update"),(d,i)->download(a,name,code,url,hash,beta,false))
                        .setNegativeButton(tr("Позже","Later"),null)
                        .setNeutralButton(tr("Пропустить","Skip"),(d,i)->p.edit().putString("skippedVersion."+branch,name).apply()).show();
                });
            } catch(FileNotFoundException missing){
                if(beta){
                    p.edit().putLong(checked,System.currentTimeMillis()).apply();
                    if(manual) a.runOnUiThread(()->toast(a,tr("Тестовых выпусков пока нет","No beta releases yet")));
                } else error(a,missing,manual);
            } catch(Exception e){ error(a,e,manual); }
            finally {busy.set(false);}
        },"Update check").start();
    }
    static void catalog(MainActivity a,Runnable refresh){
        if(!busy.compareAndSet(false,true)){
            toast(a,tr("Проверка уже идёт","Already checking"));
            return;
        }
        toast(a,tr("Загрузка списка…","Loading releases…"));
        new Thread(()->{
            try {
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                fetch("https://raw.githubusercontent.com/vakdevelop/CamRecorder/test/releases/catalog.json",out,512*1024);
                org.json.JSONArray list=new org.json.JSONArray(out.toString("UTF-8"));
                PackageInfo local=current(a);
                String[] labels=new String[list.length()];
                for(int i=0;i<labels.length;i++){
                    JSONObject item=list.getJSONObject(i);
                    String name=item.getString("versionName");
                    if(!UpdatePolicy.selectable(0,item.getInt("versionCode"),name) ||
                       !item.getString("apkUrl").equals(ROOT+"v"+name+"/CamRecorder-"+name+".apk") ||
                       !item.getString("sha256").matches("[0-9a-fA-F]{64}")) throw new IOException("Invalid catalog");
                    labels[i]=name+(item.optInt("versionCode")<local.getLongVersionCode()?tr(" · несовместима"," · incompatible"):"")+
                        (name.equals(local.versionName)?tr(" · установлена"," · installed"):"");
                }
                a.runOnUiThread(()->{
                    if(!alive(a)||!a.foreground)return;
                    new RecorderDialogBuilder(a).setTitle(tr("Тестовые релизы","Test releases"))
                        .setItems(labels,(d,i)->{
                            JSONObject item=list.optJSONObject(i);
                            String name=item.optString("versionName");
                            int code=item.optInt("versionCode");
                            if(!UpdatePolicy.selectable(local.getLongVersionCode(),code,name)){
                                toast(a,tr("Слишком старый номер сборки","Older build code"));
                                return;
                            }
                            new RecorderDialogBuilder(a).setTitle(labels[i])
                                .setMessage(item.optString(UiLanguage.english()?"en":"ru")+"\n\n"+
                                    tr("Перейти на тестовый канал и установить эту версию?","Switch to beta and install this version?"))
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(tr("Установить","Install"),(dialog,which)->{
                                    a.getSharedPreferences("recorder",MODE_PRIVATE).edit().putBoolean("beta",true).apply();
                                    refresh.run();
                                    download(a,name,code,item.optString("apkUrl"),item.optString("sha256"),true,true);
                                }).show();
                        }).setNegativeButton(android.R.string.cancel,null).show();
                });
            } catch(Exception e){error(a,e,true);}
            finally {busy.set(false);}
        },"Release catalog").start();
    }

    private static void error(Activity a,Exception e,boolean visible){
        android.util.Log.w("CamUpdate","Update failed",e);
        if(visible) a.runOnUiThread(()->{if(alive(a)) toast(a,tr("Ошибка обновления · ","Update failed · ")+e.getMessage());});
    }
    private static boolean idle(MainActivity a){
        if(!a.captureActive() && !ArchiveService.busy() && !UsbSpeedTest.running.get()) return true;
        toast(a,tr("Остановите запись и дождитесь завершения операций с USB","Stop recording and wait for USB operations to finish"));
        return false;
    }
    private static void download(MainActivity a,String name,int code,String url,String hash,boolean beta,boolean selected){
        if(!idle(a)) return;
        if(!a.getPackageManager().canRequestPackageInstalls()){
            try {
                toast(a,tr("Разрешите установку и повторите проверку","Allow installs and check again"));
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
            } catch(RuntimeException e){error(a,e,true);}
            return;
        }
        if(!busy.compareAndSet(false,true)) return;
        toast(a,tr("Скачивание обновления…","Downloading update…"));
        new Thread(()->{
            File apk=new File(a.getCacheDir(),"update.apk");
            PackageInstaller installer=a.getPackageManager().getPackageInstaller();
            int id=-1;
            try {
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(apk),digest)){
                    fetch(url,out,32*1024*1024);
                }
                if(!String.format(java.util.Locale.ROOT,"%064x",new java.math.BigInteger(1,digest.digest())).equalsIgnoreCase(hash))
                    throw new IOException("SHA-256");
                PackageInfo old=current(a),next=a.getPackageManager().getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES);
                if(next==null || !old.packageName.equals(next.packageName) || next.getLongVersionCode()!=code ||
                   !(selected ? UpdatePolicy.selectable(old.getLongVersionCode(),code,name) :
                     UpdatePolicy.accepts(old.getLongVersionCode(),old.versionName,code,name,beta)) || !name.equals(next.versionName) || next.signingInfo==null ||
                   !Arrays.equals(old.signingInfo.getApkContentsSigners(),next.signingInfo.getApkContentsSigners()))
                    throw new IOException("APK "+(next==null?"parse":next.packageName+" "+next.versionName+" cert="+(next.signingInfo!=null)));
                PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(old.packageName);
                id=installer.createSession(params);
                try(PackageInstaller.Session s=installer.openSession(id);
                    InputStream in=new FileInputStream(apk);OutputStream out=s.openWrite("base.apk",0,apk.length())){
                    byte[] b=new byte[32768];
                    for(int n;(n=in.read(b))!=-1;) out.write(b,0,n);
                    s.fsync(out);
                }
                int session=id;
                a.runOnUiThread(()->{
                    try(PackageInstaller.Session s=installer.openSession(session)){
                        if(!alive(a) || !a.foreground || beta!=a.getSharedPreferences("recorder",MODE_PRIVATE).getBoolean("beta",false) || !idle(a)){s.abandon();return;}
                        PendingIntent result=PendingIntent.getActivity(a,session,new Intent(a,AppUpdates.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0));
                        s.commit(result.getIntentSender());
                    } catch(Exception e){error(a,e,true);}
                });
                id=-1;
            } catch(Exception e){error(a,e,true);}
            finally {
                apk.delete();busy.set(false);
                if(id>=0) try{installer.abandonSession(id);}catch(RuntimeException ignored){}
            }
        },"Update download").start();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        int status=getIntent().getIntExtra(PackageInstaller.EXTRA_STATUS,1);
        try {
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
                Intent prompt=getIntent().getParcelableExtra(Intent.EXTRA_INTENT);
                startActivity(prompt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if(status!=PackageInstaller.STATUS_SUCCESS) toast(this,tr("Обновление не установлено","Update not installed"));
        } catch(RuntimeException e){toast(this,e.toString());}
        finish();
    }
}
