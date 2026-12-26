package dev.vakdeveloper.camrecorder;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

// Location callbacks and rendering share the recording worker.
final class GpsOverlay implements LocationListener {
    static final String KEY="gpsOverlay";
    private LocationManager manager;
    private boolean listening,stopped;
    private long count,lastNanos,lastTime;
    private float accuracy=-1;
    private String error;

    synchronized void failed(RuntimeException e) { error=e.getClass().getSimpleName(); }

    // Only the on-screen view gets the actual coordinates. No fix is written to disk here.
    synchronized String currentText() {
        return listening ? text() : GpsCaption.MISSING;
    }
    synchronized void describe(StringBuilder out,boolean en,String unavailable) {
        long now=SystemClock.elapsedRealtimeNanos();
        out.append(en?"\nSession — ":"\nСеанс — ").append(stopped ? (en?"last completed":"последний завершённый") :
                listening ? (en?"subscribed":"подписка активна") : (en?"no subscription":"нет подписки"));
        if (error!=null) out.append(en?"\nGPS error — ":"\nОшибка GPS — ").append(error);
        out.append(en?"\nFixes received — ":"\nПолучено измерений — ").append(count);
        if (count>0) {
            out.append(en?"\nLast fix — ":"\nПоследнее измерение — ").append(HardwareDiagnostics.time(lastTime))
               .append(String.format(java.util.Locale.ROOT,en?" · %.1f s ago":" · %.1f с назад",Math.max(0,now-lastNanos)/1e9));
            if (accuracy>=0) out.append(String.format(java.util.Locale.ROOT,en?"\nAccuracy — %.1f m":"\nТочность — %.1f м",accuracy));
        }
        if (!stopped) {
            String state;
            if (unavailable!=null) state=(en?"dashes · ":"прочерки · ")+unavailable;
            else if (!listening) state=en?"dashes · no subscription":"прочерки · нет подписки";
            else if (!GpsCaption.MISSING.equals(caption.at(now))) state=en?"coordinates":"координаты";
            else if (count>0 && now-lastNanos>=GpsCaption.MAX_AGE_NS) state=en?"dashes · no updates for 10 s or more":"прочерки · нет обновлений 10 с или дольше";
            else state=en?"dashes · waiting for a fix":"прочерки · ожидание измерения";
            out.append(en?"\nVideo overlay — ":"\nНа видео — ").append(state);
        }
    }
    private GpsCaption caption=new GpsCaption();

    static boolean allowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    void start(Context context) {
        if (!allowed(context)) return;
        try {
            manager=context.getSystemService(LocationManager.class);
            if (manager==null) throw new IllegalStateException("No location service");
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,0,this,Looper.myLooper());
            synchronized (this) { listening=true; }
        } catch (RuntimeException ex) {
            Log.w("CamRecorder","GPS unavailable",ex);
            failed(ex);
            manager=null;
        }
    }
    String text() { return caption.at(SystemClock.elapsedRealtimeNanos()); }
    @Override public synchronized void onLocationChanged(Location fix) {
        if (listening && fix!=null && fix.getElapsedRealtimeNanos()>lastNanos &&
                caption.update(fix.getLatitude(),fix.getLongitude(),fix.getElapsedRealtimeNanos())) {
            count++;
            lastNanos=fix.getElapsedRealtimeNanos();
            lastTime=fix.getTime();
            accuracy=fix.hasAccuracy()?fix.getAccuracy():-1;
        }
    }
    @Override public synchronized void onProviderDisabled(String provider) { caption=new GpsCaption(); }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String provider,int status,Bundle extras) {}
    void close() {
        synchronized (this) {
            stopped=true;
            listening=false;
            caption=new GpsCaption();
        }
        try { if (manager!=null) manager.removeUpdates(this); }
        catch (RuntimeException ex) { Log.w("CamRecorder","GPS cleanup",ex); }
        manager=null;
    }
}
