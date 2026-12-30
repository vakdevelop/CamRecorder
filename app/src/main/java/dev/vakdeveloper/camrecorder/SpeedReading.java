package dev.vakdeveloper.camrecorder;

/** The adapter supplies km/h. A repeated snapshot can be an old cached value. */
final class SpeedReading {
    static final long STALE_MS=2000;
    private double speed=Double.NaN;
    private long measured=-1;
    private int count;

    synchronized void reset() {
        speed=Double.NaN;
        measured=-1;
    }
    synchronized void accept(String value,long now,boolean event) {
        double next;
        try { next=value==null?Double.NaN:Double.parseDouble(value); }
        catch (NumberFormatException bad) { next=Double.NaN; }
        if (!(next>=0 && next<=220)) {
            measured=-1;
            return;
        }
        if (!event && next==speed) return;
        measured=now;
        speed=next;
        count++;
    }
    synchronized boolean stationary(long now) {
        return speed==0 && kmh(now)==0;
    }
    synchronized int kmh(long now) {
        return measured>=0 && now>=measured && now-measured<STALE_MS ? (int)Math.round(speed) : -1;
    }
    synchronized int samples() { return count; }
    synchronized long age(long now) { return measured<0?-1:now-measured; }
    static String label(int kmh,boolean english) {
        return (kmh<0?"—":Integer.toString(kmh))+(english?" km/h":" км/ч");
    }
}
