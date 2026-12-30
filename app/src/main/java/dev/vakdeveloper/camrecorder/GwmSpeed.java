package dev.vakdeveloper.camrecorder;

import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import java.util.concurrent.*;

// Factory GWM service only. No calls into the adapter on the GL, camera or UI thread.
final class GwmSpeed implements ServiceConnection {
    static final String KEY="speedOverlay";
    private static final String[] IDS={"car.basic.vehicle_speed"};
    private static final String CALLBACK="com.gwm.android.adapter.IDataChangedListener";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r -> new Thread(r,"GWM speed"));
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Context app;
    private final SpeedReading reading=new SpeedReading();
    private volatile boolean closed;
    private boolean bound;
    private Session current;
    private volatile String status="…";
    private final Runnable reconnect=this::connect;

    GwmSpeed(Context context) { app=context.getApplicationContext(); }
    void start() { main.post(reconnect); }
    boolean active() { return !closed; }
    boolean stationary() { return reading.stationary(SystemClock.elapsedRealtime()); }
    int kmh() { return reading.kmh(SystemClock.elapsedRealtime()); }
    void close() {
        closed=true;
        main.post(() -> { main.removeCallbacks(reconnect); disconnect(); });
    }
    private void disconnect() {
        if (current!=null) {
            Session previous=current;
            current=null;
            main.removeCallbacks(previous);
            IO.execute(previous::unsubscribe);
        }
        reading.reset();
        if (bound) {
            bound=false;
            try { app.unbindService(this); } catch (RuntimeException ignored) {}
        }
    }
    private void connect() {
        if (closed) return;
        disconnect();
        if (app.checkSelfPermission(GwmAdapter.GET)!=PackageManager.PERMISSION_GRANTED) {
            status="GET_DATA — "+(UiLanguage.english()?"denied":"нет разрешения");
            return;
        }
        try {
            bound=app.bindService(GwmAdapter.intent(app),this,Context.BIND_AUTO_CREATE);
            status=bound?"…":(UiLanguage.english()?"not connected":"нет связи");
        } catch (Exception e) { status=e.getClass().getSimpleName(); }
        main.postDelayed(reconnect,5000);
    }
    @Override public void onServiceConnected(ComponentName name,IBinder service) {
        if (closed || !bound || !GwmAdapter.COMPONENT.equals(name)) return;
        main.removeCallbacks(reconnect);
        if (current!=null) { retry(); return; }
        current=new Session(service);
        current.run();
    }
    private void retry() {
        main.removeCallbacks(reconnect);
        disconnect();
        if (!closed) main.postDelayed(reconnect,3000);
    }
    @Override public void onServiceDisconnected(ComponentName name) {
        status=UiLanguage.english()?"disconnected":"связь потеряна";
        retry();
    }
    @Override public void onBindingDied(ComponentName name) { onServiceDisconnected(name); }
    @Override public void onNullBinding(ComponentName name) { onServiceDisconnected(name); }

    private final class Session extends Binder implements Runnable {
        final IBinder remote;
        boolean subscribed,attempted;
        long lastEvent=-1;
        Session(IBinder remote) {
            this.remote=remote;
            attachInterface(null,CALLBACK);
        }
        @Override protected boolean onTransact(int code,Parcel input,Parcel output,int flags) throws RemoteException {
            if (code!=FIRST_CALL_TRANSACTION) return super.onTransact(code,input,output,flags);
            input.enforceInterface(CALLBACK);
            String key=input.readString(), value=input.readString();
            long received=SystemClock.elapsedRealtime();
            if (IDS[0].equals(key)) main.post(() -> {
                if (closed || current!=this || received<lastEvent) return;
                lastEvent=received;
                reading.accept(value,received,true);
            });
            if (output!=null) output.writeNoException();
            return true;
        }
        @Override public void run() {
            if (closed || current!=this) return;
            long sent=SystemClock.elapsedRealtime();
            if (lastEvent>=0 && sent-lastEvent<500) {
                main.postDelayed(this,250);
                return;
            }
            IO.execute(() -> {
                if (closed) return;
                if (!attempted) {
                    attempted=true;
                    try { subscribed=GwmAdapter.listen(app,remote,IDS,this); }
                    catch (Exception ignored) { /* Reads still work without callbacks. */ }
                }
                try {
                    String[] values=GwmAdapter.read(app,remote,IDS);
                    String value=values!=null && values.length==1 ? values[0] : null;
                    main.post(() -> {
                        if (closed || current!=this) return;
                        status=subscribed?(UiLanguage.english()?"subscribed":"подписка активна"):
                                (UiLanguage.english()?"polling":"опрос");
                        if (lastEvent<sent && SystemClock.elapsedRealtime()-sent<SpeedReading.STALE_MS)
                            reading.accept(value,sent,false);
                        main.postDelayed(this,250);
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        if (closed || current!=this) return;
                        status=e.getClass().getSimpleName();
                        if (subscribed && remote.isBinderAlive()) main.postDelayed(this,1000);
                        else retry();
                    });
                }
            });
        }
        void unsubscribe() {
            if (subscribed) try { GwmAdapter.listen(app,remote,null,this); } catch (Exception ignored) {}
        }
    }

    void describe(StringBuilder out,boolean en) {
        long now=SystemClock.elapsedRealtime();
        out.append("\nGWM Adapter · car.basic.vehicle_speed · ").append(status);
        out.append(en?"\nSamples — ":"\nПолучено измерений — ").append(reading.samples());
        if (closed) out.append(en?" · stopped":" · сеанс завершён");
        else {
            out.append(en?"\nOn video — ":"\nНа видео — ").append(SpeedReading.label(reading.kmh(now),en));
            long age=reading.age(now);
            if (age>=0) out.append(" · ").append(age).append(en?" ms ago":" мс назад");
        }
    }
}
