package dev.vakdeveloper.camrecorder;

import java.util.Locale;

public class GpsCaptionTest {
    public static void main(String[] args) {
        Locale.setDefault(Locale.FRANCE);
        GpsCaption gps=new GpsCaption();
        long time=1_000_000_000L;
        if (!gps.at(time).equals(GpsCaption.MISSING)) throw new AssertionError();
        gps.update(-89.1234564,179.25,time);
        gps.update(0,0,time-1);
        gps.update(91,0,time+1);
        gps.update(0,Double.NaN,time+1);
        if (!gps.at(time+1).equals("GPS  -89.123456  179.250000")) throw new AssertionError();
        if (!gps.at(time+10_000_000_000L).equals(GpsCaption.MISSING)) throw new AssertionError();
        gps.update(0,0,time*12);
        if (!gps.at(time*12).equals("GPS  0.000000  0.000000")) throw new AssertionError();
        for (long second=13;second<=73;second++) {
            gps.update(55.75,37.61,time*second);
            if (!gps.at(time*second+time/2).equals("GPS  55.750000  37.610000"))
                throw new AssertionError("Stationary vehicle");
        }
        if (!gps.at(time*83-1).equals("GPS  55.750000  37.610000") ||
                !gps.at(time*83).equals(GpsCaption.MISSING)) throw new AssertionError("Fix age");
        System.out.println("GPS captions OK");
    }
}
