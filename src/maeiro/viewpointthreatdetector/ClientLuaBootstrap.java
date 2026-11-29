package maeiro.viewpointthreatdetector;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;

import me.zed_0xff.zombie_buddy.Exposer;

public final class ClientLuaBootstrap {
    private static final String MOD_ID = "3812396995/ALifeThreatAlert";
    private static final String HEARTBEAT_SOUND_ID = "ViewpointThreatDetectorHeartbeat";
    private static final String BOOTSTRAP_SCRIPT = "ViewpointThreatDetectorBootstrap.lua";
    private static final long RETRY_INTERVAL_NANOS = 1_000_000_000L;
    private static final int MAX_LOAD_ATTEMPTS = 30;
    private static boolean loadPending;
    private static long lastAttemptNanos;
    private static int loadAttempts;
    private static boolean clientMediaReady;
    private static boolean mediaErrorLogged;

    static {
        Exposer.exposeClass(ClientLuaBootstrap.class, "ViewpointThreatDetectorClient");
    }

    private ClientLuaBootstrap() {
    }

    private static String getClientLuaDirectory() {
        try {
            URI jarUri = ClientLuaBootstrap.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path jarPath = Paths.get(jarUri);
            Path mediaDirectory = jarPath.getParent().getParent().getParent();
            if (mediaDirectory == null) return null;
            return mediaDirectory.resolve("lua").resolve("client").normalize().toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Path getClientModDirectory() {
        try {
            URI jarUri = ClientLuaBootstrap.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path jarPath = Paths.get(jarUri);
            Path modDirectory = jarPath.getParent().getParent().getParent()
                .getParent().getParent();
            return modDirectory == null ? null : modDirectory.normalize();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String getClientAssetPath(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return null;
        try {
            Path versionDirectory = getClientModDirectory().resolve("42").normalize();
            Path assetPath = versionDirectory.resolve(relativePath).normalize();
            if (!assetPath.startsWith(versionDirectory) || !Files.isRegularFile(assetPath)) return null;
            return assetPath.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean prepareClientMedia() {
        try {
            Path modDirectory = getClientModDirectory();
            if (modDirectory == null) return false;

            Class<?> fileSystemClass = Class.forName("zombie.ZomboidFileSystem");
            Object fileSystem = fileSystemClass.getField("instance").get(null);
            String soundScriptPath = getClientAssetPath("media/scripts/ViewpointThreatDetector_sounds.txt");
            if (soundScriptPath == null) return false;
            String mountedPath = (String) fileSystemClass.getMethod("getAbsolutePath", String.class)
                .invoke(fileSystem, "media/scripts/ViewpointThreatDetector_sounds.txt");
            if (mountedPath == null || !Files.isRegularFile(Paths.get(mountedPath))) {
                fileSystemClass.getMethod("setModIdToDir", String.class, String.class)
                    .invoke(fileSystem, MOD_ID, modDirectory.toString());
                fileSystemClass.getMethod("loadMod", String.class).invoke(fileSystem, MOD_ID);
            }

            Class<?> gameSoundsClass = Class.forName("zombie.GameSounds");
            Method isKnownSound = gameSoundsClass.getMethod("isKnownSound", String.class);
            if (hasPlayableSound(gameSoundsClass, isKnownSound)) return true;

            int registered = registerClientSounds(soundScriptPath, gameSoundsClass);
            if (!hasPlayableSound(gameSoundsClass, isKnownSound)) {
                throw new IllegalStateException("Threat Detector sound definitions were not registered");
            }
            System.out.println("[Viewpoint Threat Detector] Registered " + registered
                + " client sound definitions in current game registry");
            return true;
        } catch (Throwable error) {
            if (!mediaErrorLogged) {
                Throwable cause = error;
                while (cause.getCause() != null) cause = cause.getCause();
                System.out.println("[Viewpoint Threat Detector] Client media loading failed: " + cause);
                mediaErrorLogged = true;
            }
            return false;
        }
    }

    private static int registerClientSounds(String path, Class<?> gameSoundsClass) throws Exception {
        Class<?> parserClass = Class.forName("zombie.scripting.ScriptParser");
        Method parseTokens = parserClass.getMethod("parseTokens", String.class);
        String source = (String) parserClass.getMethod("stripComments", String.class)
            .invoke(null, Files.readString(Paths.get(path)));
        Class<?> scriptClass = Class.forName("zombie.scripting.objects.GameSoundScript");
        Method loadSound = scriptClass.getMethod("Load", String.class, String.class);
        Field soundField = scriptClass.getField("gameSound");
        Class<?> gameSoundClass = Class.forName("zombie.audio.GameSound");
        Method addSound = gameSoundsClass.getMethod("addSound", gameSoundClass);
        int registered = 0;

        // LoadFile only queues script bodies in B42; decode these client-only sounds directly.
        for (Object moduleToken : (List<?>) parseTokens.invoke(null, source)) {
            String module = (String) moduleToken;
            String body = module.substring(module.indexOf('{') + 1, module.lastIndexOf('}'));
            for (Object soundToken : (List<?>) parseTokens.invoke(null, body)) {
                String block = (String) soundToken;
                String[] header = block.substring(0, block.indexOf('{')).trim().split("\\s+");
                if (header.length != 2 || !header[0].equals("sound")
                    || !header[1].startsWith("ViewpointThreatDetector")) continue;

                Object script = scriptClass.getConstructor().newInstance();
                loadSound.invoke(script, header[1], block);
                addSound.invoke(null, soundField.get(script));
                registered++;
            }
        }
        return registered;
    }

    private static boolean hasPlayableSound(Class<?> gameSoundsClass, Method isKnownSound) throws Exception {
        if (!(Boolean) isKnownSound.invoke(null, HEARTBEAT_SOUND_ID)) return false;

        Object gameSound = gameSoundsClass.getMethod("getSound", String.class)
            .invoke(null, HEARTBEAT_SOUND_ID);
        if (gameSound == null) return false;

        List<?> clips = (List<?>) gameSound.getClass().getField("clips").get(gameSound);
        for (Object clip : clips) {
            String file = (String) clip.getClass().getField("file").get(clip);
            String event = (String) clip.getClass().getField("event").get(clip);
            if ((file != null && !file.isBlank()) || (event != null && !event.isBlank())) return true;
        }
        return false;
    }

    public static void beginLoadCycle() {
        clientMediaReady = false;
        mediaErrorLogged = false;
        loadPending = true;
        lastAttemptNanos = 0;
        loadAttempts = 0;
        attemptLoad();
    }

    public static void retryIfPending() {
        if (!loadPending) return;

        long now = System.nanoTime();
        if (lastAttemptNanos != 0 && now - lastAttemptNanos < RETRY_INTERVAL_NANOS) return;
        attemptLoad();
    }

    public static void markLuaLoaded() {
        loadPending = !clientMediaReady;
    }

    private static void attemptLoad() {
        if (!loadPending) return;
        if (loadAttempts >= MAX_LOAD_ATTEMPTS) {
            loadPending = false;
            return;
        }

        loadAttempts++;
        lastAttemptNanos = System.nanoTime();
        try {
            String luaDirectory = getClientLuaDirectory();
            if (luaDirectory == null) return;

            Path scriptPath = Paths.get(luaDirectory).resolve(BOOTSTRAP_SCRIPT);
            if (!Files.isRegularFile(scriptPath)) return;

            Class<?> luaManager = Class.forName("zombie.Lua.LuaManager");
            Field luaEnvironment = luaManager.getField("env");
            Field luaExposer = luaManager.getField("exposer");
            if (luaEnvironment.get(null) == null || luaExposer.get(null) == null) return;

            // Multiplayer resets sound and mod registries while Java static fields survive.
            clientMediaReady = prepareClientMedia();

            Method runLua = luaManager.getMethod("RunLua", String.class);
            if (!Modifier.isStatic(runLua.getModifiers())) return;

            Path executionScript = Files.createTempFile("ViewpointThreatDetectorBootstrap-", ".lua");
            try {
                Files.copy(scriptPath, executionScript, StandardCopyOption.REPLACE_EXISTING);
                runLua.invoke(null, executionScript.toString());
            } finally {
                try {
                    Files.deleteIfExists(executionScript);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
