package dev.vakdeveloper.camrecorder;

import java.util.Locale;

final class GpsCaption {
    static final String MISSING="GPS  --.------  ---.------";
    static final long MAX_AGE_NS=10_000_000_000L;
    private String text=MISSING;
    private long fixTime;

    boolean update(double latitude,double longitude,long elapsedNanos) {
        if (!(Math.abs(latitude)<=90 && Math.abs(longitude)<=180) || elapsedNanos<=fixTime) return false;
        fixTime=elapsedNanos;
        text=String.format(Locale.ROOT,"GPS  %.6f  %.6f",latitude,longitude);
        return true;
    }
    String at(long now) {
        return now>=fixTime && now-fixTime<MAX_AGE_NS ? text : MISSING;
    }
}
