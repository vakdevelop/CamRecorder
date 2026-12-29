package dev.vakdeveloper.camrecorder;

final class UpdatePolicy {
    static final long DAY=86400000L, HOUR=3600000L, SETTLE=10000L;
    private static final long[] RETRY={30000,60000,180000,300000,900000};

    static long retry(int failures) {
        return RETRY[Math.max(0,Math.min(failures-1,RETRY.length-1))];
    }

    static long delay(boolean beta,boolean launch,long last,long now) {
        if(due(true,beta && launch,last,now)) return 0;
        return Math.max(0,(beta?HOUR:DAY)-(now-last));
    }

    /** Absolute deadlines can be recomputed after sleep without polling the network. */
    static final class Schedule {
        long dueAt,readyAt;
        int failures;
        boolean periodic;

        void start(boolean beta,boolean launch,long last,long now) {
            failures=0;
            long delay=UpdatePolicy.delay(beta,launch,last,now);
            periodic=delay>0;
            dueAt=now+delay;
            if(!periodic) readyAt=now+SETTLE;
        }

        void reconnected(long now) {
            readyAt=now+SETTLE;
            if(failures>0) dueAt=now;
        }

        void complete(boolean beta,boolean success,long now) {
            failures=success?0:failures+1;
            periodic=success;
            dueAt=now+(success?(beta?HOUR:DAY):retry(failures));
            if(success || readyAt<=now) readyAt=0;
        }

        long next(boolean connected,boolean beta,boolean inTrip) {
            if(!connected || (periodic && beta && !inTrip)) return 0;
            return Math.max(dueAt,readyAt);
        }
    }

    static boolean due(boolean enabled,boolean beta,long last,long now) {
        return enabled && (beta || last<=0 || last>now || now-last>=DAY);
    }

    static boolean matchesInstall(String expected,String actual,long before,long updated) {
        return !expected.isEmpty() && expected.equals(actual) && updated>before;
    }

    static boolean selectable(long installedCode,long code,String name) {
        return code>=installedCode && name.matches("[0-9]+[.][0-9]+[.][0-9]+-beta[.][0-9]+");
    }

    // All betas between stable releases share the last stable versionCode.
    // The user can switch back without requesting a package downgrade.
    static boolean accepts(long installedCode, String installed, long code, String name, boolean beta) {
        if (code < installedCode || (!beta && name.contains("-beta."))) return false;
        if (code > installedCode) return true;
        if (installed.equals(name)) return false;
        if (!name.contains("-beta.")) return installed.contains("-beta.");
        if (!installed.contains("-beta.")) return true;
        String prefix = name.substring(0, name.lastIndexOf('.') + 1);
        if (!installed.startsWith(prefix)) return false;
        return new java.math.BigInteger(name.substring(prefix.length())).compareTo(
                new java.math.BigInteger(installed.substring(prefix.length()))) > 0;
    }
}
