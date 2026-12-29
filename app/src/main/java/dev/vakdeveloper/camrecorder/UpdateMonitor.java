package dev.vakdeveloper.camrecorder;

import android.content.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;

/** All scheduling and network events are serialized on the main looper. */
final class UpdateMonitor {
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static UpdateMonitor instance;
    private final Context app;
    private final SharedPreferences prefs;
    private final ConnectivityManager cm;
    private boolean active,beta,connected,registered,foreground,trip;
    private Network route;
    private boolean validated;
    private final UpdatePolicy.Schedule plan=new UpdatePolicy.Schedule();
    private GwmIgnition ignition;
    private static volatile long next;
    private static volatile String state="";
    private static volatile boolean checking;

    private UpdateMonitor(Context context) {
        app=context.getApplicationContext();
        prefs=app.getSharedPreferences("recorder",Context.MODE_PRIVATE);
        cm=app.getSystemService(ConnectivityManager.class);
        int boot=Settings.Global.getInt(app.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        if(boot!=prefs.getInt("updateBoot",-1)) {
            prefs.edit().putInt("updateBoot",boot).putBoolean("updateTrip",false)
                    .remove("later.main").remove("later.test").apply();
        }
        trip=prefs.getBoolean("updateTrip",false);
    }

    static UpdateMonitor get(Context c) {
        if(instance==null) instance=new UpdateMonitor(c);
        return instance;
    }

    private static boolean usable(NetworkCapabilities caps) {
        return caps!=null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
    }

    private final ConnectivityManager.NetworkCallback networks=new ConnectivityManager.NetworkCallback(){
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){
            if(active) network(n,caps);
        }
        @Override public void onLost(Network n){
            if(active && n.equals(route)) network(null,null);
        }
    };

    private void network(Network n,NetworkCapabilities caps) {
        boolean online=usable(caps);
        boolean confirmed=online && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        boolean changed=online && (!connected || !n.equals(route) || (confirmed && !validated));
        route=n;
        validated=confirmed;
        connected=online;
        if(changed) plan.reconnected(System.currentTimeMillis());
        schedule();
    }

    void foreground(boolean value) {
        foreground=value;
        watchIgnition();
        if(active) schedule();
    }

    private void watchIgnition() {
        // The recording service already monitors ignition while auto recording is armed.
        boolean need=active && foreground && !BootReceiver.enabled(app) && BootReceiver.supported(app);
        if(need && ignition==null) {
            ignition=new GwmIgnition(app,(mode,detail)->{ if(ignition!=null) power(mode); });
            ignition.start();
        } else if(!need && ignition!=null) {
            ignition.close();
            ignition=null;
        }
    }

    static void signal(Context c,IgnitionState.Mode mode) {
        Context app=c.getApplicationContext();
        UI.post(()->get(app).power(mode));
    }

    private void power(IgnitionState.Mode mode) {
        if(mode==IgnitionState.Mode.UNKNOWN) return;
        boolean on=IgnitionState.capture(mode);
        if(trip==on) return;
        trip=on;
        SharedPreferences.Editor edit=prefs.edit().putBoolean("updateTrip",on);
        if(on) edit.remove("later.main").remove("later.test");
        edit.apply();
        if(on) configure(true);
        else schedule();
    }

    private String branch(){return beta?"test":"main";}

    void configure(boolean launch) {
        boolean channel=prefs.getBoolean("beta",false);
        boolean reset=channel!=beta || !active;
        if(channel!=beta) AppUpdates.cancelOffer(app);
        beta=channel;
        active=prefs.getBoolean("checkUpdates",true) && !((RecorderApp)app).accessProbe()
                && UiLanguage.selected(app) && !AppUpdates.cameraOnly(app);
        watchIgnition();
        if(!active) {
            if(registered) {
                try { cm.unregisterNetworkCallback(networks); } catch(RuntimeException ignored) {}
                registered=false;
            }
            connected=false;
            AppUpdates.cancelOffer(app);
            schedule();
            return;
        }
        long now=System.currentTimeMillis();
        if(reset || launch) {
            plan.start(beta,launch,prefs.getLong("lastCheck."+branch(),0),now);
            if(plan.periodic) AppUpdates.restoreOffer(app);
        }
        if(!registered) {
            try {
                cm.registerDefaultNetworkCallback(networks,UI);
                registered=true;
            } catch(RuntimeException e) { android.util.Log.w("CamUpdate","Network events",e); }
        }
        try {
            Network n=cm.getActiveNetwork();
            network(n,n==null?null:cm.getNetworkCapabilities(n));
        } catch(RuntimeException unavailable) {
            // Some head units lack working network-state reporting. Let HTTPS decide.
            connected=true;
            schedule();
        }
    }

    private final Runnable tick=this::runCheck;
    private void runCheck(){
        if(!active) return;
        if(!registered && !connected) { configure(false); return; }
        if(next==0 || System.currentTimeMillis()<next) { schedule(); return; }
        if(!AppUpdates.query(app,null)) {
            plan.dueAt=System.currentTimeMillis()+5000;
            schedule();
        }
    }

    private void schedule() {
        UI.removeCallbacks(tick);
        next=0;
        if(!active) {state="off";return;}
        if(checking) {state="checking";return;}
        next=plan.next(connected,beta,trip || (foreground && !BootReceiver.supported(app)));
        if(!connected) {
            state="offline";
            if(!registered) UI.postDelayed(tick,30000);
            return;
        }
        long now=System.currentTimeMillis();
        if(next==0) { state="trip"; return; }
        state=plan.failures>0?"retry":plan.readyAt>now && plan.readyAt>=plan.dueAt?"settle":"scheduled";
        UI.postDelayed(tick,Math.max(0,next-now));
    }

    void begin() {
        checking=true;
        schedule();
    }

    void complete(String channel,boolean ok) {
        checking=false;
        if(!channel.equals(branch())) {schedule();return;}
        plan.complete(beta,ok,System.currentTimeMillis());
        schedule();
    }

    static String status(boolean en) {
        if(checking) return en?"Checking…":"Идёт проверка";
        switch(state) {
            case "offline":return en?"Waiting for internet":"Ожидание подключения к интернету";
            case "retry":return en?"Retry scheduled":"Запланирована повторная попытка";
            case "settle":return en?"Waiting for network to settle":"Ожидание стабильного соединения";
            case "trip":return en?"Next launch or trip":"При запуске или в следующей поездке";
            case "off":return en?"Automatic checks off":"Автопроверка отключена";
            default:return "";
        }
    }

    static String nextCheck() { long at=next; return at==0?"—":HardwareDiagnostics.time(at); }
    static String internet(Context c,boolean en) {
        try {
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            Network n=cm.getActiveNetwork();
            NetworkCapabilities caps=n==null?null:cm.getNetworkCapabilities(n);
            if(!usable(caps)) return en?"Offline":"Нет подключения";
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?
                    (en?"Available":"Доступен"):(en?"Network available, internet unconfirmed":"Сеть есть, интернет не подтверждён");
        } catch(RuntimeException e) {return "—";}
    }
}
