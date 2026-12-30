package dev.vakdeveloper.camrecorder;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.*;

public final class BootReceiver extends BroadcastReceiver {
    static void migrateStartup(Context c) {
        SharedPreferences prefs=c.getSharedPreferences("recorder",Context.MODE_PRIVATE);
        if(!prefs.contains("boot") || !supported(c)) return;
        SharedPreferences.Editor edit=prefs.edit().remove("boot");
        if(prefs.getBoolean("boot",false)) edit.putBoolean("gwmAuto",true).remove("source");
        edit.apply();
    }

    static boolean enabled(Context c) {
        return c.getSharedPreferences("recorder",Context.MODE_PRIVATE).getBoolean("gwmAuto",false);
    }
    static boolean supported(Context c) {
        return Build.VERSION.SDK_INT<=29 && H9Camera.supported() &&
                !((RecorderApp)c.getApplicationContext()).accessProbe();
    }
    static Intent request(Context c) {
        if (!supported(c) || c.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) return null;
        return new Intent(c,RecordingService.class).setAction(RecordingService.START)
            .putStringArrayListExtra("ids",new ArrayList<>(Collections.singletonList("H9")));
    }
    static void resumeAuto(Context c) {
        if (!enabled(c)) return;
        Intent start=request(c);
        if (start!=null) c.startForegroundService(start);
    }
    @Override public void onReceive(Context c,Intent event) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(event.getAction())) AppUpdates.replaced(c);
        resumeAuto(c);
    }
}
