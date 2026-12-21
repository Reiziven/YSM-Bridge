package org.reiziven.ysm_bridge.ysm;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;
import org.reiziven.ysm_bridge.network.YsmBridgeNetwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Server-side access to YSM. This class has NO compile-time dependency on YSM: everything is
 * reflective and located by structure, so it works with the obfuscated official YSM 2.6.5 (and
 * with OpenYSM's readable names) and the mod stays fully optional.
 *
 * Ordinary living entities store their model in their own persistent NBT and clients draw them
 * through a display proxy, so ANY living entity can wear ANY model. Touhou Little Maid keeps its
 * native synced model fields.
 */
// PORT: HIGH RISK. Reflection only, no compile dependency on YSM. Verify every class and method shape against the real 1.21.1 YSM jar; do not guess names. Failures here can be silent.
public final class YsmAccess {
    private static final Logger LOGGER = LoggerFactory.getLogger("ysm_bridge");
    private static final String YSM_PACKAGE = "com.elfmcys.yesstevemodel";
    private static final String MAID_CLASS =
            "com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid";

    private YsmAccess() {
    }

    public enum AssignmentResult {
        ASSIGNED, UNSUPPORTED, INCOMPATIBLE, FAILED
    }

    // ------------------------------------------------------------------ public API

    public static boolean isMaid(Entity entity) {
        return entity != null && hasType(entity, MAID_CLASS);
    }

    public static List<String> listModelsFor(Entity entity) {
        return listAllModels();
    }

    public static List<String> listAllModels() {
        Backend b = backend();
        return b == null ? new ArrayList<>() : new ArrayList<>(b.all().keySet());
    }

    public static boolean modelExists(String modelId) {
        Backend b = backend();
        return b != null && b.find(modelId).isPresent();
    }

    public static String defaultTexture(String modelId) {
        Backend b = backend();
        if (b == null) {
            return "default";
        }
        Optional<Object> data = b.find(modelId);
        if (data.isEmpty()) {
            return "default";
        }
        List<String> textures = b.textures(data.get());
        return textures.isEmpty() ? "default" : textures.get(0);
    }

    public static Optional<String> getModel(Entity entity) {
        if (isMaid(entity)) {
            try {
                if (!invokeBoolean(entity, "isYsmModel")) {
                    return Optional.empty();
                }
                Object value = invoke(entity, "getYsmModelId");
                return value instanceof String id && !id.isBlank() ? Optional.of(id) : Optional.empty();
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return Optional.empty();
            }
        }
        String id = entity.getPersistentData().getString(YsmBridgeNetwork.NBT_MODEL);
        return id.isBlank() ? Optional.empty() : Optional.of(id);
    }

    public static boolean assignModel(Entity entity, String modelId) {
        return assignModelDetailed(entity, modelId) == AssignmentResult.ASSIGNED;
    }

    // PORT: Normal mobs: save model and texture on the entity, sync, resize. Touhou Little Maid uses its own fields instead.
    public static AssignmentResult assignModelDetailed(Entity entity, String modelId) {
        if (entity == null || entity.level().isClientSide() || entity instanceof Player
                || !(entity instanceof LivingEntity)) {
            return AssignmentResult.UNSUPPORTED;
        }
        if (!modelExists(modelId)) {
            return AssignmentResult.FAILED;
        }
        if (isMaid(entity)) {
            return assignMaidModel(entity, modelId);
        }
        String texture = defaultTexture(modelId);
        CompoundTag data = entity.getPersistentData();
        data.putString(YsmBridgeNetwork.NBT_MODEL, modelId);
        data.putString(YsmBridgeNetwork.NBT_TEXTURE, texture);
        YsmBridgeNetwork.sendToTracking(entity, modelId, texture);
        entity.refreshDimensions();
        return AssignmentResult.ASSIGNED;
    }

    /** Removes a bridge assignment. Maids keep their own native model state. */
    public static boolean clearModel(Entity entity) {
        if (entity == null || entity.level().isClientSide() || isMaid(entity)) {
            return false;
        }
        CompoundTag data = entity.getPersistentData();
        if (!data.contains(YsmBridgeNetwork.NBT_MODEL)) {
            return false;
        }
        data.remove(YsmBridgeNetwork.NBT_MODEL);
        data.remove(YsmBridgeNetwork.NBT_TEXTURE);
        YsmBridgeNetwork.sendToTracking(entity, "", "");
        entity.refreshDimensions();
        return true;
    }

    // ------------------------------------------------------------------ maid (reflective)

    private static final Map<String, float[]> SCALE_CACHE = new ConcurrentHashMap<>();

    /** Width and height scale a YSM model declares in its ysm.json, as {width, height}; {1, 1} when unknown. */
    // PORT: Returns width and height scale, cached; 1 and 1 when unknown.
    public static float[] modelScale(String modelId) {
        if (modelId == null || modelId.isEmpty()) {
            return new float[]{1.0F, 1.0F};
        }
        float[] cached = SCALE_CACHE.get(modelId);
        if (cached != null) {
            return cached;
        }
        Backend b = backend();
        if (b != null) {
            Optional<Object> data = b.find(modelId);
            if (data.isPresent()) {
                float[] scale = readScale(data.get());
                if (scale != null) {
                    SCALE_CACHE.put(modelId, scale);
                    return scale;
                }
                LOGGER.warn("Could not read the size of YSM model {}; using 1.0", modelId);
            }
        }
        return new float[]{1.0F, 1.0F};
    }

    // PORT: Obfuscated fallback relies on field ORDER: first is height, second is width. Recheck against the new jar.
    private static float[] readScale(Object data) {
        try {
            Object info = invoke(data, "getLoadedModelData");
            Object props = invoke(info, "getModelProperties");
            Object w = invoke(props, "getWidthScale");
            Object h = invoke(props, "getHeightScale");
            return new float[]{(Float) w, (Float) h};
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // obfuscated build: find the properties object by its field layout instead
        }
        try {
            Object props = findProperties(data, 0);
            if (props != null) {
                Field[] fields = props.getClass().getDeclaredFields();
                fields[0].setAccessible(true);
                fields[1].setAccessible(true);
                // constructor order is (heightScale, widthScale, defaultTexture, previewAnimation, ...)
                return new float[]{fields[1].getFloat(props), fields[0].getFloat(props)};
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // falls through to null
        }
        return null;
    }

    private static Object findProperties(Object o, int depth) throws IllegalAccessException {
        if (o == null || depth > 3 || !o.getClass().getName().startsWith(YSM_PACKAGE)) {
            return null;
        }
        Field[] fields = o.getClass().getDeclaredFields();
        if (fields.length >= 4 && fields[0].getType() == float.class && fields[1].getType() == float.class
                && fields[2].getType() == String.class && fields[3].getType() == String.class) {
            return o;
        }
        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()
                    || field.getType() == String.class) {
                continue;
            }
            field.setAccessible(true);
            Object found = findProperties(field.get(o), depth + 1);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
    private static boolean hasType(Object object, String className) {
        try {
            return Class.forName(className, false, object.getClass().getClassLoader()).isInstance(object);
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    // PORT: Calls maid methods by name and signature. Verify them in the 1.21.1 maid mod.
    private static AssignmentResult assignMaidModel(Entity maid, String modelId) {
        try {
            invoke(maid, "setIsYsmModel", new Class<?>[]{boolean.class}, true);
            invoke(maid, "setYsmModel",
                    new Class<?>[]{String.class, String.class, Component.class},
                    modelId, defaultTexture(modelId), Component.literal(modelId));
            return AssignmentResult.ASSIGNED;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return AssignmentResult.FAILED;
        }
    }

    private static boolean invokeBoolean(Object target, String name) throws ReflectiveOperationException {
        Object result = invoke(target, name);
        return result instanceof Boolean value && value;
    }

    private static Object invoke(Object target, String name) throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(name);
        return method.invoke(target);
    }

    private static Object invoke(Object target, String name, Class<?>[] parameterTypes, Object... args)
            throws ReflectiveOperationException {
        Method method = target.getClass().getMethod(name, parameterTypes);
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw exception;
        }
    }

    // ------------------------------------------------------------------ model registry (reflective)

    private static volatile Backend backend;
    private static volatile boolean backendFailed;

    private static Backend backend() {
        Backend b = backend;
        if (b != null || backendFailed) {
            return b;
        }
        synchronized (YsmAccess.class) {
            if (backend == null && !backendFailed) {
                try {
                    backend = Backend.create();
                    LOGGER.info("YSM model registry resolved ({})", backend.description);
                } catch (Throwable t) {
                    backendFailed = true;
                    LOGGER.error("Could not locate the YSM server model registry", t);
                }
            }
            return backend;
        }
    }

    private static final class Backend {
        final Method allMethod;
        final Method findMethod;
        final boolean readableNames;
        final String description;
        private final Map<Class<?>, Method[]> textureCache = new ConcurrentHashMap<>();

        Backend(Method allMethod, Method findMethod, boolean readableNames, String description) {
            this.allMethod = allMethod;
            this.findMethod = findMethod;
            this.readableNames = readableNames;
            this.description = description;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> all() {
            try {
                Object r = allMethod.invoke(null);
                return r == null ? Collections.emptyMap() : (Map<String, Object>) r;
            } catch (Throwable t) {
                LOGGER.error("Reading the YSM model map failed", t);
                return Collections.emptyMap();
            }
        }

        @SuppressWarnings("unchecked")
        Optional<Object> find(String id) {
            try {
                Object r = findMethod.invoke(null, id);
                return r == null ? Optional.empty() : (Optional<Object>) r;
            } catch (Throwable t) {
                return Optional.empty();
            }
        }

        @SuppressWarnings("unchecked")
        List<String> textures(Object data) {
            try {
                Method[] pair = textureCache.computeIfAbsent(data.getClass(), c -> resolveTextureAccessors(c));
                if (pair == null || pair[0] == null) {
                    return Collections.emptyList();
                }
                Object info = pair[0].invoke(data);
                if (info == null) {
                    return Collections.emptyList();
                }
                Object list = pair[1].invoke(info);
                return list == null ? Collections.emptyList() : (List<String>) list;
            } catch (Throwable t) {
                return Collections.emptyList();
            }
        }

        // PORT: Finds the texture list by readable names, else by method shape.
        private Method[] resolveTextureAccessors(Class<?> data) {
            try {
                if (readableNames) {
                    Method info = data.getMethod("getModelInfo");
                    return new Method[]{info, info.getReturnType().getMethod("getTextures")};
                }
                for (Method m : data.getDeclaredMethods()) {
                    int mod = m.getModifiers();
                    if (!Modifier.isPublic(mod) || Modifier.isStatic(mod) || m.getParameterCount() != 0
                            || !m.getReturnType().getName().startsWith(YSM_PACKAGE)) {
                        continue;
                    }
                    for (Method t : m.getReturnType().getDeclaredMethods()) {
                        if (Modifier.isPublic(t.getModifiers()) && !Modifier.isStatic(t.getModifiers())
                                && t.getParameterCount() == 0 && t.getReturnType() == List.class) {
                            return new Method[]{m, t};
                        }
                    }
                }
            } catch (Throwable t) {
                LOGGER.error("Could not resolve YSM texture accessors for {}", data.getName(), t);
            }
            return null;
        }

        // PORT: Tries the readable manager class first, then searches the obfuscated YSM classes.
        static Backend create() throws Exception {
            ClassLoader cl = YsmAccess.class.getClassLoader();
            try {
                Class<?> mgr = Class.forName(YSM_PACKAGE + ".model.ServerModelManager", false, cl);
                return new Backend(mgr.getMethod("getServerModelInfo"), mgr.getMethod("getModelDefinition", String.class),
                        true, "readable names");
            } catch (ClassNotFoundException ignored) {
                // official build: obfuscated, located by structure below
            }
            Class<?> mgr = findObfuscatedManager(cl);
            Method all = null;
            Method find = null;
            for (Method m : mgr.getDeclaredMethods()) {
                int mod = m.getModifiers();
                if (!Modifier.isPublic(mod) || !Modifier.isStatic(mod)) {
                    continue;
                }
                if (all == null && m.getParameterCount() == 0 && m.getReturnType() == Map.class) {
                    all = m;
                } else if (find == null && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                        && m.getReturnType() == Optional.class) {
                    find = m;
                }
            }
            if (all == null || find == null) {
                throw new IllegalStateException("Manager class " + mgr.getName() + " lacks the expected methods");
            }
            return new Backend(all, find, false, "obfuscated, manager " + mgr.getName());
        }

        /** Static Map<String, YsmType> getter + static Optional(String) + a ServerPlayer parameter. */
        // PORT: Scans the top-level package inside the YSM mod file.
        private static Class<?> findObfuscatedManager(ClassLoader cl) throws Exception {
            Path dir = null;
            for (IModFileInfo info : ModList.get().getModFiles()) {
                Path p = info.getFile().findResource("com", "elfmcys", "yesstevemodel");
                if (p != null && Files.isDirectory(p)) {
                    dir = p;
                    break;
                }
            }
            if (dir == null) {
                throw new IllegalStateException("YSM mod file not found");
            }
            List<String> names = new ArrayList<>();
            try (Stream<Path> s = Files.list(dir)) {
                s.forEach(p -> {
                    String n = p.getFileName().toString();
                    if (n.endsWith(".class") && n.indexOf('$') < 0) {
                        names.add(n.substring(0, n.length() - 6));
                    }
                });
            }
            Class<?> found = null;
            for (String n : names) {
                try {
                    Class<?> c = Class.forName(YSM_PACKAGE + "." + n, false, cl);
                    if (looksLikeManager(c)) {
                        if (found != null) {
                            LOGGER.warn("More than one manager candidate: {} and {}", found.getName(), c.getName());
                        } else {
                            found = c;
                        }
                    }
                } catch (Throwable ignored) {
                    // references something absent here; not our target
                }
            }
            if (found == null) {
                throw new IllegalStateException("No class in YSM matches the model manager shape");
            }
            return found;
        }

        // PORT: Shape test: static map of models, static lookup by string, and a static method taking a server player.
        private static boolean looksLikeManager(Class<?> c) {
            boolean map = false;
            boolean find = false;
            boolean player = false;
            for (Method m : c.getDeclaredMethods()) {
                int mod = m.getModifiers();
                if (!Modifier.isStatic(mod)) {
                    continue;
                }
                if (Modifier.isPublic(mod) && m.getParameterCount() == 0 && m.getReturnType() == Map.class) {
                    Type g = m.getGenericReturnType();
                    if (g instanceof ParameterizedType pt && pt.getActualTypeArguments().length == 2
                            && pt.getActualTypeArguments()[0] == String.class
                            && pt.getActualTypeArguments()[1] instanceof Class<?> v
                            && v.getName().startsWith(YSM_PACKAGE)) {
                        map = true;
                    }
                }
                if (Modifier.isPublic(mod) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                        && m.getReturnType() == Optional.class) {
                    find = true;
                }
                for (Class<?> p : m.getParameterTypes()) {
                    if (p == ServerPlayer.class) {
                        player = true;
                    }
                }
            }
            return map && find && player;
        }
    }
}
