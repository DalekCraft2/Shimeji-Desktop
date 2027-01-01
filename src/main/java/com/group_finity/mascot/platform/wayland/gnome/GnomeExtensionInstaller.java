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
import java.util.Map;

/** Install the bundled Shimeji GNOME Shell extension into the current user's extension directory. */
public final class GnomeExtensionInstaller {
    private static final String UUID = "shimeji-overlay@group-finity";

    private GnomeExtensionInstaller() {}

    public static void main(String[] args) {
        try {
            String dataHome = System.getenv("XDG_DATA_HOME");
            Path data = dataHome == null || dataHome.isEmpty()
                    ? Paths.get(System.getProperty("user.home"), ".local", "share")
                    : Paths.get(dataHome);
            install(data.resolve("gnome-shell").resolve("extensions"));
            System.out.println("Installed Shimeji Overlay extension. Log out/in, then enable " + UUID + ".");
        } catch (IOException e) {
            System.err.println("Could not install the Shimeji GNOME Shell extension: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void install(Path extensions) throws IOException {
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

    private static IOException conflict(Path target) {
        return new IOException("an existing extension differs at " + target
                + ". Remove it through GNOME Extensions before reinstalling.");
    }
}
