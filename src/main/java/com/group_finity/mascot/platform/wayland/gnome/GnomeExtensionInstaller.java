package com.group_finity.mascot.platform.wayland.gnome;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Install and enable the bundled Shimeji GNOME Shell extension. */
public final class GnomeExtensionInstaller {
    private static final String UUID = "shimeji-overlay@group-finity";

    private GnomeExtensionInstaller() {}

    public static void main(String[] args) {
        boolean enable = false;
        for (String arg : args) {
            if ("--enable".equals(arg) || "-e".equals(arg)) {
                enable = true;
            }
        }
        try {
            install();
            if (enable) {
                enableExtension();
            }
            System.out.println("Installed Shimeji Overlay extension (" + UUID + ")."
                    + (enable ? " Enabled via gsettings." : " Enable it via GNOME Extensions or `gnome-extensions enable " + UUID + "`."));
        } catch (IOException | InterruptedException e) {
            System.err.println("Could not install the Shimeji GNOME Shell extension: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Installs the extension files into the user's GNOME extension directory. */
    public static void install() throws IOException {
        String dataHome = System.getenv("XDG_DATA_HOME");
        Path data = dataHome == null || dataHome.isEmpty()
                ? Paths.get(System.getProperty("user.home"), ".local", "share")
                : Paths.get(dataHome);
        Path extensions = data.resolve("gnome-shell").resolve("extensions");

        Map<String, byte[]> files = new LinkedHashMap<>();
        for (String name : new String[]{"metadata.json", "extension.js"}) {
            try (InputStream in = GnomeExtensionInstaller.class.getResourceAsStream("/gnome-extension/" + name)) {
                if (in == null) throw new IOException("missing bundled file " + name);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) != -1;) bytes.write(buffer, 0, n);
                files.put(name, bytes.toByteArray());
            }
        }
        Path target = extensions.resolve(UUID);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) throw conflict(target);
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                Path installed = target.resolve(file.getKey());
                if (!Files.isRegularFile(installed, LinkOption.NOFOLLOW_LINKS)
                        || Files.size(installed) != file.getValue().length
                        || !Arrays.equals(Files.readAllBytes(installed), file.getValue())) throw conflict(target);
            }
            return;
        }

        Files.createDirectories(extensions);
        Path staging = Files.createTempDirectory(extensions, ".shimeji-");
        try {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                Files.write(staging.resolve(file.getKey()), file.getValue());
            }
            Files.move(staging, target);
        } finally {
            for (String name : files.keySet()) Files.deleteIfExists(staging.resolve(name));
            Files.deleteIfExists(staging);
        }
    }

    /**
     * Enables the extension by appending its UUID to the
     * {@code org.gnome.shell enabled-extensions} GSettings key via the
     * {@code gsettings} command-line tool.
     *
     * @throws IOException          if gsettings cannot be run
     * @throws InterruptedException if the gsettings process is interrupted
     */
    public static void enableExtension() throws IOException, InterruptedException {
        List<String> current = getEnabledExtensions();
        if (current.contains(UUID)) {
            System.out.println("Extension " + UUID + " is already enabled.");
            return;
        }
        current.add(UUID);
        String value = gsettingsListValue(current);
        ProcessBuilder pb = new ProcessBuilder("gsettings", "set",
                "org.gnome.shell", "enabled-extensions", value);
        pb.inheritIO();
        Process process = pb.start();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException("gsettings set org.gnome.shell enabled-extensions exited with code " + exitCode);
        }
        System.out.println("Enabled " + UUID + " via gsettings.");
    }

    private static List<String> getEnabledExtensions() throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("gsettings", "get",
                "org.gnome.shell", "enabled-extensions");
        pb.redirectErrorStream(true);
        Process process = pb.start();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException("gsettings get org.gnome.shell enabled-extensions exited with code " + exitCode);
        }
        String output = new String(process.getInputStream().readAllBytes()).trim();
        return parseGsettingsList(output);
    }

    /**
     * Parses a GVariant array string like {@code ['a@b', 'c@d']} or
     * {@code @as []} into a list of strings.
     */
    private static List<String> parseGsettingsList(String output) {
        // Handle empty array
        if (output.equals("@as []") || output.equals("[]")) {
            return new java.util.ArrayList<>();
        }
        // Strip the type prefix if present (e.g. "@as ")
        int bracket = output.indexOf('[');
        if (bracket >= 0) {
            output = output.substring(bracket);
        }
        output = output.trim();
        if (output.equals("[]")) {
            return new java.util.ArrayList<>();
        }
        // Remove surrounding brackets
        if (output.startsWith("[") && output.endsWith("]")) {
            output = output.substring(1, output.length() - 1);
        }
        java.util.List<String> result = new java.util.ArrayList<>();
        if (output.isBlank()) {
            return result;
        }
        // Split on comma, stripping quotes and whitespace
        for (String item : output.split(",")) {
            String trimmed = item.trim();
            if (trimmed.startsWith("'") && trimmed.endsWith("'")) {
                trimmed = trimmed.substring(1, trimmed.length() - 1);
            } else if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                trimmed = trimmed.substring(1, trimmed.length() - 1);
            }
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private static String gsettingsListValue(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append("'").append(values.get(i).replace("'", "\\'")).append("'");
        }
        sb.append("]");
        return sb.toString();
    }

    private static IOException conflict(Path target) {
        return new IOException("an existing extension differs at " + target
                + ". Remove it through GNOME Extensions before reinstalling.");
    }
}
