package dev.isxander.controlify.driver.sdl;

import dev.isxander.controlify.platform.main.PlatformMainUtil;
import dev.isxander.controlify.utils.CUtil;
import dev.isxander.controlify.utils.Platform;
import dev.isxander.controlify.utils.log.ControlifyLogger;
import dev.isxander.sdl3java.api.version.SdlVersionConst;
import dev.isxander.sdl3java.api.version.SdlVersionRecord;
import dev.isxander.sdl3java.jna.SdlNativeLibraryLoader;
import net.minecraft.Util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static dev.isxander.sdl3java.api.SdlInit.*;
import static dev.isxander.sdl3java.api.SdlSubSystemConst.*;
import static dev.isxander.sdl3java.api.error.SdlError.*;
import static dev.isxander.sdl3java.api.hints.SdlHints.*;
import static dev.isxander.sdl3java.api.hints.SdlHintConsts.*;
import static dev.isxander.sdl3java.api.version.SdlVersion.*;

public class SDL3NativesManager {
    private static final String SDL3_VERSION = getJavaBindingsVersion() + "." + SdlVersionConst.SDL_COMMIT;
    private static final Map<Target, NativeFileInfo> NATIVE_LIBRARIES = Map.of(
            new Target(Platform.WINDOWS, true, false), new NativeFileInfo("win32-x86-64", "SDL3.dll"),
            new Target(Platform.LINUX, true, false), new NativeFileInfo("linux-x86-64", "libSDL3.so"),
            new Target(Platform.LINUX, true, true), new NativeFileInfo("linux-aarch64", "libSDL3.so"),
            new Target(Platform.MAC, true, false), new NativeFileInfo("darwin-x86-64", "libSDL3.dylib"),
            new Target(Platform.MAC, true, true), new NativeFileInfo("darwin-aarch64", "libSDL3.dylib")
    );
    private static boolean loaded = false;
    private static boolean attemptedLoad = false;

    private static CompletableFuture<Boolean> initFuture;

    private static final ControlifyLogger logger = CUtil.LOGGER.createSubLogger("SDL3NativesManager");

    public static CompletableFuture<Boolean> loadBundledAndStart() {
        if (initFuture != null)
            return initFuture;

        if (attemptedLoad)
            return initFuture = CompletableFuture.completedFuture(loaded);

        attemptedLoad = true;

        if (loadBundledNativeAndStart()) {
            return initFuture;
        }

        CUtil.LOGGER.warn("Bundled SDL3 native could not load; skipping SDL3 initialization.");
        return initFuture = CompletableFuture.completedFuture(false);
    }

    private static boolean loadBundledNativeAndStart() {
        if (initFuture != null) {
            throw new IllegalStateException("Tried to start offline mode but initialization already in progress.");
        }

        Path path;
        if (CUtil.IS_POJAV_LAUNCHER) {
            logger.log("Detected PojavLauncher.");
            String nativesFolderName = System.getenv("POJAV_NATIVEDIR");
            if (nativesFolderName == null || nativesFolderName.isBlank()) {
                logger.error("PojavLauncher did not provide POJAV_NATIVEDIR.");
                return false;
            }
            path = Path.of(nativesFolderName).toAbsolutePath().resolve("libSDL3.so");
        } else {
            try {
                path = extractBundledNative();
            } catch (IOException e) {
                logger.error("Failed to extract the bundled SDL3 native.", e);
                return false;
            }
        }

        try {
            SdlNativeLibraryLoader.loadLibSDL3FromFilePathNow(path.toString());
        } catch (UnsatisfiedLinkError e) {
            if (CUtil.IS_POJAV_LAUNCHER) {
                logger.error("Failed to find SDL3, even though PojavLauncher should provide it. Is it up to date?");
            }

            return false;
        }

        initFuture = new CompletableFuture<>();

        try {
            startSDL3();
            loaded = true;
            initFuture.complete(true);
        } catch (Throwable t) {
            CUtil.LOGGER.error("Failed to start SDL3", t);
            initFuture.complete(false);
            return false;
        }

        return true;
    }

    private static Path extractBundledNative() throws IOException {
        NativeFileInfo library = NATIVE_LIBRARIES.get(Target.CURRENT);
        if (library == null) {
            throw new IOException("No bundled SDL3 native for " + Target.CURRENT.formatted());
        }

        Path destination = library.getNativePath();
        Path staged = destination.resolveSibling(destination.getFileName() + ".staged");
        Files.createDirectories(destination.getParent());
        try (InputStream source = SDL3NativesManager.class.getResourceAsStream(library.resourcePath())) {
            if (source == null) {
                throw new IOException("Missing bundled SDL3 resource " + library.resourcePath());
            }
            Files.copy(source, staged, StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            try {
                Files.move(
                        staged,
                        destination,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(staged, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staged);
        }
        return destination;
    }

    /**
     * Initialises SDL3 after it has been loaded by JNA.
     */
    private static void startSDL3() {
        SDL_SetHint(SDL_HINT_JOYSTICK_HIDAPI, "1");
        SDL_SetHint(SDL_HINT_JOYSTICK_ENHANCED_REPORTS, "1");
        SDL_SetHint(SDL_HINT_JOYSTICK_HIDAPI_STEAM, "1");
        SDL_SetHint(SDL_HINT_JOYSTICK_ROG_CHAKRAM, "1");
        SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");
        SDL_SetHint(SDL_HINT_JOYSTICK_LINUX_DEADZONES, "1");

        SdlVersionRecord nativesVersion = SdlVersionRecord.fromPacked(SDL_GetVersion());
        SdlVersionRecord javaVersion = SDL_GetJavaBindingsVersion();
        logger.log("Loading SDL3 version: {}. Java bindings targeting: {}", nativesVersion, javaVersion);
        if (!nativesVersion.equals(javaVersion)) {
            throw new IllegalStateException(
                    "Bundled SDL3 version " + nativesVersion + " does not match Java bindings " + javaVersion
            );
        }

        // initialise SDL with just joystick and gamecontroller subsystems
        if (!SDL_Init(SDL_INIT_JOYSTICK | SDL_INIT_GAMEPAD | SDL_INIT_EVENTS | SDL_INIT_AUDIO)) {
            CUtil.LOGGER.error("Failed to initialise SDL3: {}", SDL_GetError());
            throw new RuntimeException("Failed to initialise SDL3: " + SDL_GetError());
        }

        logger.log("Successfully initialised SDL subsystems");
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static boolean hasAttemptedLoad() {
        return attemptedLoad;
    }

    public static boolean isSupportedOnThisPlatform() {
        return Target.CURRENT.hasNativeLibrary();
    }

    private static SdlVersionRecord getJavaBindingsVersion() {
        return new SdlVersionRecord(
                SdlVersionConst.SDL_MAJOR_VERSION,
                SdlVersionConst.SDL_MINOR_VERSION,
                SdlVersionConst.SDL_MICRO_VERSION
        );
    }

    public record Target(Platform platform, boolean is64Bit, boolean isARM) {
        public static final Target CURRENT = Util.make(() -> {
            Platform platform = Platform.current();

            String arch = System.getProperty("os.arch");
            boolean is64bit = arch.contains("64");
            boolean isARM = arch.contains("arm") || arch.contains("aarch");

            return new Target(platform, is64bit, isARM);
        });

        public boolean hasNativeLibrary() {
            return NATIVE_LIBRARIES.containsKey(this);
        }

        public String formatted() {
            return platform().name() + " 64bit=" + is64Bit() + ";isARM=" + isARM();
        }
    }

    public record NativeFileInfo(String folderName, String fileName) {
        public String resourcePath() {
            return "/" + folderName + "/" + fileName;
        }

        public Path getNativePath() {
            return getSearchPath()
                    .resolve(folderName)
                    .resolve(fileName);
        }

        public Path getSearchPath() {
            return PlatformMainUtil.getGameDir()
                    .resolve("controlify-natives")
                    .resolve(SDL3_VERSION);
        }
    }
}
