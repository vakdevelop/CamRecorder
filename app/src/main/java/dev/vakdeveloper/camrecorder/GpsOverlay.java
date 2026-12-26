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
    private GpsCaption caption=new GpsCaption();

    static boolean allowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    void start(Context context) {
        if (!allowed(context)) return;
        try {
            manager=context.getSystemService(LocationManager.class);
            if (manager!=null) manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,0,this,Looper.myLooper());
        } catch (RuntimeException ex) {
            Log.w("CamRecorder","GPS unavailable",ex);
            close();
        }
    }
    String text() { return caption.at(SystemClock.elapsedRealtimeNanos()); }
    @Override public void onLocationChanged(Location fix) {
        if (manager!=null && fix!=null) caption.update(fix.getLatitude(),fix.getLongitude(),fix.getElapsedRealtimeNanos());
    }
    @Override public void onProviderDisabled(String provider) { caption=new GpsCaption(); }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String provider,int status,Bundle extras) {}
    void close() {
        try { if (manager!=null) manager.removeUpdates(this); }
        catch (RuntimeException ex) { Log.w("CamRecorder","GPS cleanup",ex); }
        manager=null;
    }
}
