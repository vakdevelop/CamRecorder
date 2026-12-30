package dev.vakdeveloper.camrecorder;

import android.content.*;
import java.io.*;
import java.util.concurrent.*;

/** Optional vendor framework, no settings changes or recording commands. */
final class DvrStatus {
    static String describe(Context context){
        StringBuilder b=new StringBuilder(UiLanguage.english()?"\n\nFACTORY DVR":"\n\nШТАТНЫЙ РЕГИСТРАТОР DVR");
        for(String suffix:new String[]{"dvr","dvr.camera.parameters","dvr.ip.address"}){
            String key="persist.vendor.gwm.cfg."+suffix;
            b.append("\n").append(key).append(" · ");
            Process p=null;
            try{
                p=new ProcessBuilder("/system/bin/getprop",key).start();
                if(!p.waitFor(700,TimeUnit.MILLISECONDS)) throw new IOException("тайм-аут");
                try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){
                    String v=r.readLine();
                    b.append(v==null||v.trim().isEmpty()?(UiLanguage.english()?"no data":"нет данных"):v.trim());
                }
            }catch(Exception e){b.append(HardwareDiagnostics.error(e));}
            finally{if(p!=null)p.destroy();}
        }
        for(String pkg:new String[]{"com.gwm.app.dvr","com.gwm.app.exdvr","com.gwm.dvrprovider"}){
            b.append("\n").append(pkg).append(" · ");
            try{b.append(context.getPackageManager().getPackageInfo(pkg,0).versionName);}
            catch(Exception e){b.append(UiLanguage.english()?"not visible":"не видно");}
        }
        return b.toString();
    }

}
