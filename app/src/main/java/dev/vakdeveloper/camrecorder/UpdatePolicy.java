package dev.vakdeveloper.camrecorder;

final class UpdatePolicy {
    static final long DAY=86400000L;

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
