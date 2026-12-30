package dev.vakdeveloper.camrecorder;

/** Transient recorder UI. Persist only the diagnostic history. */
final class IncidentNotice {
    private String text="";
    private long until;
    synchronized void set(String message,long now,long ttl) {
        text=message;
        until=ttl==0 ? Long.MAX_VALUE : now+ttl;
    }
    synchronized String display(String normal,long now) {
        return now<until ? text : normal;
    }
}
