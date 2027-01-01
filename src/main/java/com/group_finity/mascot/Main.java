package com.group_finity.mascot;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.group_finity.mascot.behavior.BehaviorExecutionException;
import com.group_finity.mascot.config.BehaviorInstantiationException;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.config.ConfigurationException;
import com.group_finity.mascot.config.Entry;
import com.group_finity.mascot.image.Filter;
import com.group_finity.mascot.image.ImagePairs;
import com.group_finity.mascot.image.ImageUtils;
import com.group_finity.mascot.imagesetchooser.ImageSetChooser;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.sound.Sounds;
import com.jthemedetecor.OsThemeDetector;
import org.apache.commons.exec.OS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.LogManager;

/**
 * Program entry point.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public class Main {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    /**
     * The path to the configuration directory.
     * Also functions as a path representing the name of the configuration directory.
     */
    public static final Path CONFIG_DIRECTORY = Path.of("conf");
    /**
     * The path to the image directory.
     * Also functions as a path representing the name of the image directory.
     */
    public static final Path IMAGE_DIRECTORY = Path.of("img");
    /**
     * The path to the sound directory.
     * Also functions as a path representing the name of the sound directory.
     */
    public static final Path SOUND_DIRECTORY = Path.of("sound");
    /** The path to the settings file. */
    public static final Path SETTINGS_FILE = CONFIG_DIRECTORY.resolve("settings.properties");
    /** The path to the logging file. */
    public static final Path LOGGING_FILE = CONFIG_DIRECTORY.resolve("logging.properties");
    /** The path to the icon file. */
    public static final Path ICON_FILE = IMAGE_DIRECTORY.resolve("icon.png");

    /**
     * An array of all valid names for the actions file.
     */
    private static final String[] ACTIONS_FILENAMES = {
            "actions.xml", "動作.xml", "one.xml", "1.xml"
    };

    /**
     * An array of all valid names for the behaviors file.
     */
    private static final String[] BEHAVIORS_FILENAMES = {
            "behaviors.xml", "behavior.xml", "行動.xml", "two.xml", "2.xml"
    };

    /**
     * Constant for an empty array of strings.
     * This is used to save memory by only allocating one empty array.
     */
    // If we had enough stray constants to warrant creating a Constants class, I would have put this in there.
    // Alas, we don't have that many constants.
    public static final String[] EMPTY_STRING_ARRAY = new String[0];

    static {
        try (InputStream input = Files.newInputStream(LOGGING_FILE)) {
            LogManager.getLogManager().readConfiguration(input);
        } catch (final IOException | SecurityException e) {
            log.error("Failed to load log properties", e);
        }
    }

    /**
     * The instance of the program.
     *
     * @see #getInstance()
     */
    private static final Main INSTANCE = new Main();

    /**
     * The manager that is used for all mascots.
     *
     * @see #getManager()
     */
    private final Manager manager = new Manager();

    /**
     * The currently selected image sets that were loaded successfully.
     * This only includes the image sets that were selected in the image set chooser, and not their dependencies.
     *
     * @see #setActiveImageSets(Collection)
     */
    private final List<String> activeImageSets = new ArrayList<>();

    /**
     * Maps an image set to its corresponding configuration.
     *
     * @see #loadConfiguration(String)
     * @see #getConfiguration(String)
     */
    private final Map<String, Configuration> configurations = new ConcurrentHashMap<>();

    /**
     * A collection of configurations that failed to load.
     * This is used to avoid attempting to load these configurations more than once.
     */
    private final Collection<String> failedConfigurations = new ArrayList<>();

    /**
     * The user settings data.
     *
     * @see #getSettings()
     */
    private final Settings settings = new Settings();

    /**
     * The resource bundle for the language that is currently selected by the user.
     *
     * @see #getLanguageBundle()
     * @see #loadLanguage(Locale)
     */
    private ResourceBundle languageBundle;

    /**
     * The icon for the program.
     * Should be accessed through {@link #getIcon()}, which initializes this field if it is {@code null}.
     *
     * @see #getIcon()
     */
    private static BufferedImage icon;

    /**
     * The {@link JFrame} instance used for displaying windows and dialogs.
     *
     * @see #getFrame()
     */
    private static JFrame frame;

    /**
     * The container for the program's tray icon and its associated popup menu.
     *
     * @see #getTrayMenu()
     */
    private final TrayMenu trayMenu = new TrayMenu();

    /**
     * Gets the instance of the program.
     *
     * @return the instance of the program
     */
    // TODO: Refactor this away entirely.
    public static Main getInstance() {
        return INSTANCE;
    }

    /**
     * Gets the {@link JFrame} instance used for displaying windows and dialogs.
     *
     * @return the {@code JFrame} instance
     */
    static JFrame getFrame() {
        return frame;
    }

    /**
     * Displays an error dialog with the specified message.
     *
     * @param message the message to display
     */
    public static void showError(String message) {
        showError(message, null);
    }

    /**
     * Displays an error dialog with the specified message.
     * The specified throwable will be stringified and appended to the message.
     *
     * @param message the message to display
     * @param exception the throwable to append to the message
     */
    public static void showError(String message, Throwable exception) {
        showError(frame, message, exception);
    }

    /**
     * Displays an error dialog in the specified component with the specified message.
     *
     * @param parentComponent the component in which the dialog will be displayed
     * @param message the message to display
     */
    public static void showError(Component parentComponent, String message) {
        showError(parentComponent, message, null);
    }

    /**
     * Displays an error dialog with the specified message in the specified component.
     * The specified throwable will be stringified and appended to the message.
     *
     * @param parentComponent the component in which the dialog will be displayed
     * @param message the message to display
     * @param exception the throwable to append to the message
     */
    public static void showError(Component parentComponent, String message, Throwable exception) {
        ResourceBundle languageBundle = INSTANCE.languageBundle;
        if (exception != null) {
            StringBuilder messageBuilder = new StringBuilder(message);
            do {
                Class<? extends Throwable> exceptionClass = exception.getClass();
                if (exceptionClass.getModule().getName().equals(Main.class.getModule().getName()) &&
                        exceptionClass != com.group_finity.mascot.platform.x11.X.X11Exception.class) {
                    // If it's a Shimeji exception, only append the exception message
                    messageBuilder.append(System.lineSeparator()).append(exception.getMessage());
                } else if (exception instanceof SAXParseException sax) {
                    messageBuilder.append(System.lineSeparator()).append("Line ").append(sax.getLineNumber()).append(": ").append(exception.getMessage());
                } else {
                    messageBuilder.append(System.lineSeparator()).append(exception);
                }
                exception = exception.getCause();
            }
            while (exception != null);
            messageBuilder.append(System.lineSeparator()).append(languageBundle == null ?
                    "See log for more details." : languageBundle.getString("SeeLogForDetails"));
            message = messageBuilder.toString();
        }
        String title = languageBundle == null ? "Error" : languageBundle.getString("Error");
        // TODO: Call this on the EDT safely without letting other windows appear in front of it before it's closed
        JOptionPane.showMessageDialog(parentComponent, message, title, JOptionPane.ERROR_MESSAGE);
    }

    /**
     * The entry point for the program.
     * <p>
     * Supported arguments:
     * <ul>
     *   <li>{@code --install-gnome-extension}: install the bundled Shimeji
     *       GNOME Shell extension into the user's extension directory</li>
     *   <li>{@code --enable}: used together with
     *       {@code --install-gnome-extension} to also enable the extension
     *       via gsettings (no manual step required)</li>
     * </ul>
     * If none of these arguments are present, the normal application starts.
     */
    public static void main(String[] args) {
        boolean installGnomeExtension = false;
        boolean enableGnomeExtension = false;
        for (String arg : args) {
            if ("--install-gnome-extension".equals(arg)) {
                installGnomeExtension = true;
            } else if ("--enable".equals(arg)) {
                enableGnomeExtension = true;
            }
        }
        if (installGnomeExtension) {
            try {
                com.group_finity.mascot.platform.wayland.gnome.GnomeExtensionInstaller.main(
                        enableGnomeExtension ? new String[]{"--enable"} : new String[0]);
            } catch (Throwable t) {
                log.error("Failed to install GNOME Shell extension", t);
                System.exit(1);
            }
            return;
        }
        main();
    }

    /**
     * The internal entry point that starts the application.
     */
    static void main() {
        try {
            SwingUtilities.invokeAndWait(() -> {
                // Load theme before any Swing components are created
                updateLookAndFeel();
                // Create frame before anything else happens, in case showError() gets called
                frame = new JFrame();
                // Setting the icon image for the root frame allows child dialog windows to inherit its icon
                frame.setIconImage(getIcon());
            });
        } catch (InterruptedException | InvocationTargetException e) {
            // Wrap these in a RuntimeException instead of adding a throws clause to the method signature
            // because I can't be bothered to describe the situations in which these are thrown in the doc comment
            throw new RuntimeException(e);
        }
        OsThemeDetector.getDetector().registerListener(Main::updateLookAndFeel);

        try {
            INSTANCE.run();
        } catch (OutOfMemoryError err) {
            // TODO: Investigate whether this handling of OutOfMemoryError is safe. If we're really out of memory,
            //  then I doubt we would have the memory required to create and display an error message dialog.
            log.error("Out of memory. There are probably too many "
                    + "Shimeji mascots in the image folder for your computer to handle. "
                    + "Select fewer image sets or move some to the "
                    + "img/unused folder and try again.", err);
            showError("""
                    Out of memory. There are probably too many
                    Shimeji mascots for your computer to handle.
                    Select fewer image sets or move some to the
                    img/unused folder and try again.""");
            System.exit(0);
        }
    }

    /**
     * Initializes the program.
     */
    public void run() {
        // Load settings
        settings.load(SETTINGS_FILE);

        // Add hook to save settings when the program shuts down
        Runtime.getRuntime().addShutdownHook(new Thread(() -> settings.save(SETTINGS_FILE)));

        // Load language
        loadLanguage(settings.language);

        // Get the image sets to use
        if (!settings.alwaysShowShimejiChooser && !settings.activeImageSets.isEmpty()) {
            activeImageSets.addAll(settings.activeImageSets);
        }

        String nameOverride = settings.shimejiEeNameOverride;
        try {
            SwingUtilities.invokeAndWait(() -> {
                // Display progress window whilst we load mascot configurations
                ProgressWindow progressWindow = new ProgressWindow(frame, true);
                progressWindow.setIndeterminate(true);
                if (nameOverride.isEmpty()) {
                    progressWindow.setTitleMessage("ShimejiEE");
                } else {
                    progressWindow.setTitle(nameOverride);
                }
                progressWindow.setStatusMessage("LoadingImageSets");
                SwingWorker<Void, Void> worker = new SwingWorker<>() {
                    @Override
                    protected Void doInBackground() {
                        // Load mascot configurations
                        loadSelectedConfigurations();
                        return null;
                    }

                    @Override
                    protected void done() {
                        progressWindow.dispose();
                    }
                };
                worker.addPropertyChangeListener(evt -> {
                    if (evt.getPropertyName().equals("progress")) {
                        int progress = (Integer) evt.getNewValue();
                        progressWindow.setProgress(progress);
                    }
                });
                worker.execute();
                progressWindow.display();
                // Check whether the worker is done, in case it finished before the progress window was displayed
                if (worker.isDone()) {
                    progressWindow.dispose();
                }

                // Create the tray icon
                trayMenu.createTrayIcon();
            });
        } catch (InterruptedException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }

        // Initialize the environment
        if (settings.windowedMode) {
            try {
                /*
                 * If in windowed mode, initialize the environment on the EDT before loading any mascots
                 * so the mascots spawn at the correct positions
                 */
                SwingUtilities.invokeAndWait(() -> NativeFactory.getInstance().getEnvironment().init());
            } catch (InterruptedException | InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        } else {
            NativeFactory.getInstance().getEnvironment().init();
        }

        // Register GNOME Shell integration callbacks if using the GNOME backend
        if (NativeFactory.getInstance().getEnvironment()
                instanceof com.group_finity.mascot.platform.wayland.GNOMEShellEnvironment) {
            com.group_finity.mascot.platform.wayland.GNOMEShellEnvironment gnomeEnv =
                    (com.group_finity.mascot.platform.wayland.GNOMEShellEnvironment)
                            NativeFactory.getInstance().getEnvironment();
            gnomeEnv.setControlsCallback(() -> {
                // The GNOME extension requests opening the controls window.
                // Show the tray menu as the controls UI.
                java.awt.EventQueue.invokeLater(() -> {
                    TrayMenu trayMenu = Main.getInstance().getTrayMenu();
                    // TrayMenu is shown via the tray icon click; here we just
                    // log the request. Full integration can be added later.
                    log.info("GNOME extension requested controls");
                });
            });
            gnomeEnv.setMenuEscapeCallback(() -> {
                // MenuEscape: dismiss active mascot popup. Handled per-mascot
                // via the Wayland pointer input path in GNOMEShellEnvironment.
            });
        }

        // If GNOME Shell was detected but the extension is missing, inform the
        // user before falling back to X11.
        if (com.group_finity.mascot.platform.wayland.WaylandNativeFactory.gnomeExtensionMissing()) {
            java.awt.EventQueue.invokeLater(() -> {
                Main.showError("""
                    GNOME Shell detected, but the Shimeji Overlay extension is not installed.

                    To use mascots on GNOME Wayland:
                    1. Install the extension: run the GnomeExtensionInstaller class,
                       or copy src/main/resources/gnome-extension/ to
                       ~/.local/share/gnome-shell/extensions/shimeji-overlay@group-finity/
                    2. Log out/in (or restart GNOME Shell)
                    3. Enable "Shimeji Overlay" in GNOME Extensions

                    Falling back to the X11 backend.""");
            });
        }

        // Create a mascot for each active image set
        createActiveImageSetMascots();

        manager.start();
    }

    /**
     * Shows the image set chooser if there are no image sets selected, and then loads the selected image sets.
     * If none of the selected image sets' configurations successfully load, the process repeats.
     */
    private void loadSelectedConfigurations() {
        Runnable runnable = null;
        do {
            if (activeImageSets.isEmpty()) {
                if (runnable == null) {
                    runnable = () -> {
                        List<String> selectedImageSets = new ImageSetChooser(frame, true).display();
                        if (selectedImageSets == null) {
                            exit();
                        } else {
                            activeImageSets.addAll(selectedImageSets);
                        }
                    };
                }
                try {
                    SwingUtilities.invokeAndWait(runnable);
                } catch (InterruptedException | InvocationTargetException e) {
                    throw new RuntimeException(e);
                }
            }

            // Load mascot configurations
            for (int index = 0; index < activeImageSets.size(); index++) {
                String imageSet = activeImageSets.get(index);
                if (!loadConfiguration(imageSet)) {
                    // failed to load
                    activeImageSets.remove(imageSet);
                    index--;
                }
            }
            // Clear any items that were added to this collection during the loading sequence
            failedConfigurations.clear();
        }
        while (activeImageSets.isEmpty());
    }

    /**
     * Loads the configuration files for the specified image set.
     *
     * @param imageSet the image set to load
     * @return {@code true} if the configuration was loaded successfully; {@code false} otherwise
     */
    private boolean loadConfiguration(final String imageSet) {
        if (configurations.containsKey(imageSet)) {
            return true;
        } else if (failedConfigurations.contains(imageSet)) {
            return false;
        }
        try {
            Path actionsFile = getActionsFilePath(imageSet);

            log.info("Reading action file \"{}\" for image set \"{}\"", actionsFile, imageSet);

            DocumentBuilderFactory builderFactory = DocumentBuilderFactory.newInstance();
            builderFactory.setIgnoringComments(true);
            DocumentBuilder builder = builderFactory.newDocumentBuilder();

            final Document actionsDocument;
            try (InputStream input = Files.newInputStream(actionsFile)) {
                actionsDocument = builder.parse(input);
            }

            Configuration configuration = new Configuration();

            // Store this Entry in a variable so we can reuse it when determining this image set's dependencies
            Entry actionsEntry = new Entry(actionsDocument.getDocumentElement());
            configuration.load(actionsEntry, imageSet);

            /* It's possible (albeit unlikely) that the different config files may use different schemas.
            Therefore, we need to save the action file's schema into a variable before loading any other files
            so the Configuration's schema doesn't get overwritten when loading those files.
            We will use this schema when determining this image set's dependencies. */
            ResourceBundle actionsSchema = configuration.getSchema();

            Path behaviorsFile = getBehaviorsFilePath(imageSet);

            log.info("Reading behavior file \"{}\" for image set \"{}\"", behaviorsFile, imageSet);

            final Document behaviorsDocument;
            try (InputStream input = Files.newInputStream(behaviorsFile)) {
                behaviorsDocument = builder.parse(input);
            }

            configuration.load(new Entry(behaviorsDocument.getDocumentElement()), imageSet);

            try {
                Path infoFile = getInfoFilePath(imageSet);

                log.info("Reading information file \"{}\" for image set \"{}\"", infoFile, imageSet);

                final Document infoDocument;
                try (InputStream input = Files.newInputStream(infoFile)) {
                    infoDocument = builder.parse(input);
                }

                configuration.load(new Entry(infoDocument.getDocumentElement()), imageSet);
            } catch (FileNotFoundException ignored) {
                // Information file is optional, so ignore if it's missing
            }

            configuration.validate();

            configurations.put(imageSet, configuration);

            // Determine the dependencies for this image set
            configuration.readDependencies(actionsSchema);
            Collection<String> dependencies = configuration.getDependencies();
            for (String dependency : dependencies) {
                if (!configurations.containsKey(dependency)) {
                    loadConfiguration(dependency);
                }
            }

            return true;
        } catch (IOException | ParserConfigurationException | SAXException | ConfigurationException |
                 RuntimeException e) {
            log.error("Failed to load configuration for image set \"{}\"", imageSet, e);
            showError(String.format(languageBundle.getString("FailedLoadConfigErrorMessage"), imageSet), e);
            configurations.remove(imageSet);
            ImagePairs.removeAll(imageSet);
            Sounds.removeAll(imageSet);
            failedConfigurations.add(imageSet);
        }

        return false;
    }

    /**
     * Gets the path to the file that contains the action data for the specified image set.
     * The {@code img/[imageSet]/conf/} directory is searched first, followed by the {@code conf/[imageSet]/} directory,
     * and lastly the {@code conf/} directory.
     *
     * @param imageSet the image set whose actions file path is to be returned
     * @return the path to the specified image set's actions file
     * @throws FileNotFoundException if the specified image set's actions file cannot be found
     */
    public static Path getActionsFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            for (String name : ACTIONS_FILENAMES) {
                Path filePath = dir.resolve(name);
                if (Files.isRegularFile(filePath)) {
                    return filePath;
                }
            }
        }

        throw new FileNotFoundException("Could not find action file for image set: " + imageSet);
    }

    /**
     * Gets the path to the file that contains the behavior data for the specified image set.
     * The {@code img/[imageSet]/conf/} directory is searched first, followed by the {@code conf/[imageSet]/} directory,
     * and lastly the {@code conf/} directory.
     *
     * @param imageSet the image set whose behaviors file path is to be returned
     * @return the path to the specified image set's behaviors file
     * @throws FileNotFoundException if the specified image set's behaviors file cannot be found
     */
    public static Path getBehaviorsFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            for (String name : BEHAVIORS_FILENAMES) {
                Path filePath = dir.resolve(name);
                if (Files.isRegularFile(filePath)) {
                    return filePath;
                }
            }
        }

        throw new FileNotFoundException("Could not find behavior file for image set: " + imageSet);
    }

    /**
     * Gets the path to the file that contains the information data for the specified image set.
     * The {@code img/[imageSet]/conf/} directory is searched first, followed by the {@code conf/[imageSet]/} directory,
     * and lastly the {@code conf/} directory.
     *
     * @param imageSet the image set whose information file path is to be returned
     * @return the path to the specified image set's information file
     * @throws FileNotFoundException if the specified image set's information file cannot be found
     */
    public static Path getInfoFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            Path filePath = dir.resolve("info.xml");
            if (Files.isRegularFile(filePath)) {
                return filePath;
            }
        }

        throw new FileNotFoundException("Could not find information file for image set: " + imageSet);
    }

    /**
     * Gets the path to the specified sound file for the specified image set.
     * The {@code img/[imageSet]/sound/} directory is searched first, followed by the {@code sound/[imageSet]/} directory,
     * and lastly the {@code sound/} directory.
     *
     * @param imageSet the image set that uses the sound file
     * @param soundFile the name of the sound file
     * @return the path to the specified sound file for the specified image set
     * @throws FileNotFoundException if the specified sound file for the specified image set cannot be found
     */
    public static Path getSoundFilePath(String imageSet, String soundFile) throws FileNotFoundException {
        Path[] soundDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(SOUND_DIRECTORY),
                SOUND_DIRECTORY.resolve(imageSet),
                SOUND_DIRECTORY
        };

        for (Path dir : soundDirs) {
            Path filePath = dir.resolve(soundFile);
            if (Files.isRegularFile(filePath)) {
                return filePath;
            }
        }

        throw new FileNotFoundException("Could not find sound file \"" + soundFile + "\" for image set \"" + imageSet + '"');
    }

    /**
     * Creates one mascot for each active image set, and displays the respective image set's information window
     * if it has one and the window has not previously been dismissed by the user.
     */
    void createActiveImageSetMascots() {
        for (String imageSet : activeImageSets) {
            if (configurations.get(imageSet).getSplashImagePath() != null &&
                    (settings.alwaysShowInformationScreen || !settings.informationDismissed.contains(imageSet))) {
                SwingUtilities.invokeLater(() -> {
                    InformationWindow info = new InformationWindow();
                    info.init(imageSet, configurations.get(imageSet));
                    info.display();
                });
                setMascotInformationDismissed(imageSet);
            }
            createMascot(imageSet);
        }
    }

    /**
     * Creates a {@link Mascot} with a randomly selected image set.
     */
    public void createMascot() {
        int length = activeImageSets.size();
        if (length == 0) {
            return;
        }
        int random = (int) (length * Math.random());
        createMascot(activeImageSets.get(random));
    }

    /**
     * Creates a {@link Mascot} with the specified image set.
     *
     * @param imageSet the image set to use
     */
    public void createMascot(String imageSet) {
        log.info("Creating mascot with image set \"{}\"", imageSet);

        // Create one mascot
        final Mascot mascot = new Mascot(imageSet);

        // Create it outside the bounds of the screen
        mascot.getAnchor().setLocation(-4000, -4000);

        // Randomize the initial orientation
        mascot.setLookRight(Math.random() < 0.5);

        try {
            mascot.setBehavior(getConfiguration(imageSet).buildNextBehavior(null, mascot));
            manager.add(mascot);
        } catch (final BehaviorInstantiationException | BehaviorExecutionException e) {
            // Not sure why this says "first action" instead of "first behavior", but changing it would require changing all of the translations, so...
            log.error("Failed to initialize the first action for mascot \"{}\"", mascot, e);
            showError(String.format(languageBundle.getString("FailedInitialiseFirstActionErrorMessage"), mascot), e);
            mascot.dispose();
        } catch (RuntimeException e) {
            log.error("Could not create mascot \"{}\"", mascot, e);
            showError(String.format(languageBundle.getString("CouldNotCreateShimejiErrorMessage"), imageSet), e);
            mascot.dispose();
        }
    }

    /**
     * Loads the resource bundle for the specified locale.
     *
     * @param locale the locale whose resource bundle is to be loaded
     * @see #getLanguageBundle()
     */
    void loadLanguage(Locale locale) {
        try {
            URL[] urls = {CONFIG_DIRECTORY.toUri().toURL()};
            try (URLClassLoader loader = new URLClassLoader(urls)) {
                languageBundle = ResourceBundle.getBundle("language", locale, loader);
            }
        } catch (IOException e) {
            log.error("Failed to load language file for locale {}", locale.toLanguageTag(), e);
            showError("The language file for locale " + locale.toLanguageTag() + " could not be loaded. Ensure that you have the latest Shimeji language.properties in your conf directory.");
            exit();
        }
    }

    /**
     * Marks the information window as dismissed for the specified image set,
     * preventing the specified image set's information window from reappearing in the future.
     *
     * @param imageSet the image set whose information window is to be marked as dismissed
     */
    private void setMascotInformationDismissed(final String imageSet) {
        if (!settings.informationDismissed.contains(imageSet)) {
            settings.informationDismissed.add(imageSet);
        }
    }

    /**
     * Sets whether the behavior with the specified name is enabled for the image set used by the specified mascot.
     *
     * @param name the name of the behavior whose enabled state is to be set
     * @param mascot the mascot whose image set will be affected by this operation
     * @param enabled {@code true} to enable the specified behavior; {@code false} to disable the specified behavior
     */
    public void setMascotBehaviorEnabled(final String name, final Mascot mascot, boolean enabled) {
        List<String> list;
        if (settings.disabledBehaviors.containsKey(mascot.getImageSet())) {
            list = settings.disabledBehaviors.get(mascot.getImageSet());
        } else {
            list = new ArrayList<>();
        }

        if (list.contains(name) && enabled) {
            list.remove(name);
        } else if (!list.contains(name) && !enabled) {
            list.add(name);
        }

        if (list.isEmpty()) {
            settings.disabledBehaviors.remove(mascot.getImageSet());
        } else {
            settings.disabledBehaviors.put(mascot.getImageSet(), list);
        }
    }

    /**
     * Clears all loaded configuration, image, and sound data and reloads all active image sets.
     * One mascot is created for each active image set after the configurations have been loaded.
     */
    void reloadAllImageSets() {
        boolean isExit = manager.isExitOnLastRemoved();
        manager.setExitOnLastRemoved(false);
        manager.disposeAll();

        // Wipe all loaded data
        ImagePairs.clear();
        Sounds.clear();
        configurations.clear();

        // Load mascot configurations
        loadSelectedConfigurations();

        // Create a mascot for each active image set
        createActiveImageSetMascots();

        manager.setExitOnLastRemoved(isExit);
    }

    /**
     * Reloads all loaded image data without reloading mascot configurations.
     */
    void reloadAllImagePairs() {
        final double scaling = settings.scaling;
        final Filter filter = settings.filter;
        final double opacity = settings.opacity;
        for (String imageSet : configurations.keySet()) {
            try {
                ImagePairs.reloadAll(imageSet, scaling, filter, opacity);
            } catch (IOException e) {
                log.error("Failed to reload image pairs for image set \"{}\"", imageSet, e);
                showError(String.format(languageBundle.getString("FailedLoadConfigErrorMessage"), imageSet), e);
                manager.remainNone(imageSet);
                failedConfigurations.add(imageSet);
            }
        }
        manager.markAllDirty();

        if (!failedConfigurations.isEmpty()) {
            // Use setActiveImageSets to unload the data of all image sets whose images failed to be reloaded,
            // as well as any of their dependencies that are not active image sets
            Collection<String> newActiveImageSets = new ArrayList<>(activeImageSets);
            newActiveImageSets.removeAll(failedConfigurations);
            failedConfigurations.clear();
            setActiveImageSets(newActiveImageSets);
        }
    }

    /**
     * Replaces the current set of active image sets without modifying
     * valid image sets that are already active. Does nothing if {@code newImageSets == null}.
     *
     * @param newImageSets all the image sets that should now be active
     * @author LavenderSnek
     * @author Kilkakon (did some tweaks)
     */
    void setActiveImageSets(Collection<String> newImageSets) {
        if (newImageSets == null || activeImageSets.equals(newImageSets)) {
            return;
        }

        if (activeImageSets.isEmpty()) {
            boolean isExit = manager.isExitOnLastRemoved();
            manager.setExitOnLastRemoved(false);

            activeImageSets.addAll(newImageSets);
            // Load mascot configurations
            loadSelectedConfigurations();
            // Create a mascot for each active image set
            createActiveImageSetMascots();

            manager.setExitOnLastRemoved(isExit);
            return;
        }

        // I don't think there would be enough image sets chosen at any given
        // time for it to be worth using HashSet, but I might be wrong
        Collection<String> toRemove = new ArrayList<>(activeImageSets);
        toRemove.removeAll(newImageSets);

        Collection<String> toAdd = new ArrayList<>();
        // Collection of image sets to keep loaded when calling removeActiveImageSet
        Collection<String> toRetain = new ArrayList<>();
        for (String imageSet : newImageSets) {
            // We only want to call addActiveImageSet on the image set if it isn't already active
            if (!activeImageSets.contains(imageSet)) {
                toAdd.add(imageSet);
            }
            // Keep this image set and all of its dependencies loaded if it is active
            if (!toRetain.contains(imageSet)) {
                toRetain.add(imageSet);
            }
            populateCollectionWithDependencies(imageSet, toRetain);
        }

        boolean isExit = manager.isExitOnLastRemoved();
        manager.setExitOnLastRemoved(false);

        if (!toRemove.isEmpty()) {
            for (String r : toRemove) {
                removeActiveImageSet(r, toRetain);
            }
        }

        if (!toAdd.isEmpty()) {
            for (String a : toAdd) {
                addActiveImageSet(a);
            }
        }

        // Clear any items that were added to this collection during the loading sequence
        failedConfigurations.clear();

        if (activeImageSets.isEmpty()) {
            // All configurations failed to load, so prompt the user to select image sets again
            loadSelectedConfigurations();

            // Create a mascot for each active image set
            createActiveImageSetMascots();
        }

        manager.setExitOnLastRemoved(isExit);
    }

    /**
     * Recursively populates the specified collection with all dependencies of the specified image set.
     *
     * @param imageSet the image set whose dependencies should be added to the collection
     * @param dependencies the collection to populate
     */
    private void populateCollectionWithDependencies(String imageSet, Collection<String> dependencies) {
        if (configurations.containsKey(imageSet)) {
            for (String dependency : configurations.get(imageSet).getDependencies()) {
                if (!dependencies.contains(dependency)) {
                    dependencies.add(dependency);
                    populateCollectionWithDependencies(dependency, dependencies);
                }
            }
        }
    }

    /**
     * Removes the specified image set from the list of active image sets. If the image set is not present in the
     * specified collection of image sets to ignore, then it is unloaded and any mascots of that image set are disposed.
     *
     * @param imageSet the image set to remove
     * @param setsToIgnore a collection of image sets that should not be unloaded. This should be populated with image
     * sets that have been selected in the image set chooser, along with all of their dependencies. If the specified
     * image set depends on an image set that is not in this collection (i.e., an image set that has not been selected
     * in the image set chooser and is not a dependency of another active image set), that dependency will also be
     * unloaded and its mascots will be disposed.
     * @see #setActiveImageSets(Collection)
     */
    private void removeActiveImageSet(String imageSet, Collection<String> setsToIgnore) {
        // Remove the image set from the active image set list regardless of whether it's in setsToIgnore, because
        // an image set can be loaded without being active if that image set is a dependency of another image set
        activeImageSets.remove(imageSet);
        if (!setsToIgnore.contains(imageSet)) {
            setsToIgnore.add(imageSet);
            manager.remainNone(imageSet);
            Collection<String> dependencies = configurations.get(imageSet).getDependencies();
            configurations.remove(imageSet);
            ImagePairs.removeAll(imageSet);
            Sounds.removeAll(imageSet);

            if (!dependencies.isEmpty()) {
                for (String dependency : dependencies) {
                    removeActiveImageSet(dependency, setsToIgnore);
                }
            }
        }
    }

    /**
     * Loads the specified image set's configuration if it is not yet loaded. If the configuration is loaded
     * successfully, the image set is added to the list of active image sets and a mascot of the image set is created.
     * If the specified image set's configuration is not yet loaded and its information has not been seen,
     * its information window will be shown after the configuration has loaded.
     *
     * @param imageSet the image set to add
     * @see #setActiveImageSets(Collection)
     */
    private void addActiveImageSet(String imageSet) {
        if (configurations.containsKey(imageSet)) {
            activeImageSets.add(imageSet);
            createMascot(imageSet);
        } else if (!failedConfigurations.contains(imageSet)) {
            if (loadConfiguration(imageSet)) {
                activeImageSets.add(imageSet);
                if (configurations.get(imageSet).getSplashImagePath() != null &&
                        (settings.alwaysShowInformationScreen || !settings.informationDismissed.contains(imageSet))) {
                    InformationWindow info = new InformationWindow();
                    info.init(imageSet, configurations.get(imageSet));
                    info.display();
                    setMascotInformationDismissed(imageSet);
                }
                createMascot(imageSet);
            }
        }
    }

    /**
     * Gets the manager that is used for all mascots.
     *
     * @return the mascot manager
     */
    Manager getManager() {
        return manager;
    }

    /**
     * Gets the configuration associated with the specified image set.
     *
     * @param imageSet the image set whose associated configuration is to be returned
     * @return the image set's associated configuration
     */
    public Configuration getConfiguration(String imageSet) {
        return configurations.get(imageSet);
    }

    /**
     * Gets the user settings data.
     *
     * @return the user settings data
     */
    public Settings getSettings() {
        return settings;
    }

    /**
     * Gets the resource bundle for the language that is currently selected by the user.
     *
     * @return the currently selected language's resource bundle
     * @see #loadLanguage(Locale)
     */
    public ResourceBundle getLanguageBundle() {
        return languageBundle;
    }

    /**
     * Gets the container for the program's tray icon and its associated popup menu.
     *
     * @return the tray menu container
     */
    TrayMenu getTrayMenu() {
        return trayMenu;
    }

    /**
     * Disposes all mascots, stops the manager, and exits the program.
     */
    public void exit() {
        manager.disposeAll();
        manager.stop();
        System.exit(0);
    }

    /** Updates the {@link LookAndFeel} of the application based on the current OS and whether it's using dark/light mode. */
    private static void updateLookAndFeel() {
        final boolean isDark = OsThemeDetector.isSupported() && OsThemeDetector.getDetector().isDark();
        updateLookAndFeel(isDark);
    }

    /**
     * Updates the {@link LookAndFeel} of the application based on the current OS and whether it's using dark/light mode.
     *
     * @param isDark whether the system is currently using a dark theme
     */
    private static void updateLookAndFeel(boolean isDark) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> updateLookAndFeel(isDark));
            return;
        }

        if (OS.isFamilyMac()) {
            if (isDark) {
                FlatMacDarkLaf.setup();
            } else {
                FlatMacLightLaf.setup();
            }


            FlatLaf.updateUI();
            return;
        }

        if (isDark) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        FlatLaf.updateUI();
    }

    /**
     * Gets the icon for the program as a {@link BufferedImage}.
     * If the icon has not yet been loaded, it is read from the icon file.
     * If a custom icon has been placed at the path {@code img/icon.png}, then it will be loaded.
     * Otherwise, the default icon will be loaded.
     *
     * @return The loaded {@link BufferedImage} icon, or a blank image if loading fails.
     */
    public static BufferedImage getIcon() {
        if (icon != null) {
            return icon;
        }

        if (Files.isRegularFile(ICON_FILE)) {
            try (InputStream input = Files.newInputStream(ICON_FILE)) {
                icon = ImageUtils.toCompatibleImage(ImageIO.read(input));
                return icon;
            } catch (final IOException e) {
                log.warn("Failed to load custom icon file", e);
            }
        }

        try (InputStream input = Objects.requireNonNull(Main.class.getResourceAsStream("/icon.png"))) {
            icon = ImageUtils.toCompatibleImage(ImageIO.read(input));
            return icon;
        } catch (final IOException e) {
            log.warn("Failed to load default icon file", e);
        }

        icon = ImageUtils.createCompatibleImage(16, 16);
        return icon;
    }
}
