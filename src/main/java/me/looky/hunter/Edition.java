package me.looky.hunter;

import java.io.InputStream;
import java.util.Properties;

public final class Edition {

    public static final boolean BASIC = detect();

    private Edition() {
    }

    private static boolean detect() {
        try (InputStream in = Edition.class.getResourceAsStream("/edition.properties")) {
            if (in == null) return false;
            Properties p = new Properties();
            p.load(in);
            return "basic".equalsIgnoreCase(p.getProperty("edition", "full").trim());
        } catch (Throwable t) {
            return false;
        }
    }

    public static String name() {
        return BASIC ? "Basic" : "Full";
    }
}
