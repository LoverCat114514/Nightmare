package nightmare;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The prebuilt libraries an APK carries must be the ones the app's code pins.
 *
 * ⚠ This fork COMMITS `assets/ditlibs/` (unlike upstream, where the folder is
 * gitignored), so a stale copy can still sit in a checkout that has not pulled
 * the new engine: the pin moves with the engine, the files do not.
 *
 * Why: an APK built with the new DiT engine's pin and the previous engine's
 * Hexagon libraries looks fine and every DiT model dies one second after its
 * launch.
 *
 * Plain Java with no Gradle type in it: `app/build.gradle.kts` calls it before
 * a dev or release build, and the app's unit tests compile the same file
 * (`StagedLibsTest`).
 */
public final class StagedLibs {
    private StagedLibs() {}

    private static final Pattern DIT_PIN = Pattern.compile("\"(libggml-htp-v\\d+\\.so)\" to\\s+\"([0-9a-f]{64})\"");

    /** `DitEngine.SKELS`: file name in assets/ditlibs to sha256. */
    public static Map<String, String> ditPins(String ditEngineKt) {
        Map<String, String> pins = new LinkedHashMap<>();
        Matcher m = DIT_PIN.matcher(ditEngineKt);
        while (m.find()) pins.put(m.group(1), m.group(2));
        return pins;
    }

    /**
     * What is wrong with [dir] against [pins], empty when nothing is. Only files
     * named like [family] are looked at. A set that is missing as a whole is a
     * problem only when [required]: a clean clone builds without it.
     */
    public static List<String> problems(Map<String, String> pins, File dir, Pattern family, boolean required) throws IOException {
        List<String> bad = new ArrayList<>();
        if (pins.isEmpty()) {
            bad.add("no pinned files were found in the source: the check itself is broken");
            return bad;
        }
        TreeSet<String> staged = new TreeSet<>();
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (family.matcher(f.getName()).matches()) staged.add(f.getName());
        if (staged.isEmpty()) {
            if (required) bad.add("none of the " + pins.size() + " files is there");
            return bad;
        }
        for (Map.Entry<String, String> p : pins.entrySet()) {
            if (!staged.remove(p.getKey())) { bad.add(p.getKey() + " is missing"); continue; }
            String got = sha256(new File(dir, p.getKey()));
            if (!got.equals(p.getValue())) bad.add(p.getKey() + " is " + got.substring(0, 12) + ", the app pins " + p.getValue().substring(0, 12));
        }
        for (String extra : staged) bad.add(extra + " is not pinned");
        return bad;
    }

    public static List<String> ditProblems(String ditEngineKt, File ditlibs, boolean required) throws IOException {
        return problems(ditPins(ditEngineKt), ditlibs, Pattern.compile(".*\\.so"), required);
    }

    public static String sha256(File f) throws IOException {
        try {
            StringBuilder s = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()))) s.append(String.format("%02x", b));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
