package com.alextang.randomtree;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * 通过 WorldGit 公开方法校验玩家是否真的能修改当前分支世界。
 */
final class WorldGitAccess {
    private static final String STRICT_MAIN_WORLD = "world";

    private final JavaPlugin plugin;

    WorldGitAccess(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    EditDecision canEditWorld(Player player, World world) {
        if (world == null) {
            return EditDecision.deny("无法确认目标世界。");
        }

        String worldName = world.getName();
        if (STRICT_MAIN_WORLD.equalsIgnoreCase(worldName)) {
            return EditDecision.deny("主世界 world 严格禁止生成随机树。");
        }

        Plugin worldGit = Bukkit.getPluginManager().getPlugin("WorldGit");
        if (worldGit == null || !worldGit.isEnabled()) {
            return EditDecision.deny("未检测到 WorldGit，无法确认当前分支是否可修改。");
        }

        try {
            String mainWorld = readMainWorld(worldGit);
            if (worldName.equalsIgnoreCase(mainWorld)) {
                return EditDecision.deny("主世界 " + mainWorld + " 禁止生成随机树。");
            }

            Object branchManager = invoke(worldGit, "branchManager");
            Optional<?> branchOptional = castOptional(invoke(branchManager, "findByWorld", worldName));
            if (branchOptional.isEmpty()) {
                return EditDecision.deny("当前世界不是 WorldGit 分支世界，禁止生成随机树。");
            }

            Object branch = branchOptional.get();
            if (!isEditableStatus(branch)) {
                return EditDecision.deny("该分支当前不是可编辑状态，禁止生成随机树。");
            }
            if (!castBoolean(invoke(branchManager, "canModifyBranch", player, branch))) {
                return EditDecision.deny("你没有当前分支的修改权限，禁止生成随机树。");
            }
            return EditDecision.allow(readBounds(branch));
        } catch (ReflectiveOperationException | RuntimeException exception) {
            plugin.getLogger().warning("WorldGit 权限校验失败: " + exception.getMessage());
            return EditDecision.deny("WorldGit 权限校验失败，已取消生成。");
        }
    }

    private String readMainWorld(Plugin worldGit) throws ReflectiveOperationException {
        Object pluginConfig = invoke(worldGit, "pluginConfig");
        Object mainWorld = invoke(pluginConfig, "mainWorld");
        return String.valueOf(mainWorld);
    }

    private boolean isEditableStatus(Object branch) throws ReflectiveOperationException {
        Object status = invoke(branch, "status");
        String statusName = status instanceof Enum<?> enumValue
                ? enumValue.name()
                : String.valueOf(status);
        String normalized = statusName.toUpperCase(Locale.ROOT);
        return normalized.equals("ACTIVE") || normalized.equals("REJECTED");
    }

    private Bounds readBounds(Object branch)
            throws ReflectiveOperationException {
        return new Bounds(
                castInt(invoke(branch, "minX")),
                castInt(invoke(branch, "minY")),
                castInt(invoke(branch, "minZ")),
                castInt(invoke(branch, "maxX")),
                castInt(invoke(branch, "maxY")),
                castInt(invoke(branch, "maxZ"))
        );
    }

    private Object invoke(Object target, String methodName, Object... args)
            throws ReflectiveOperationException {
        Method method = findMethod(target.getClass(), methodName, args);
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

    private Method findMethod(Class<?> type, String methodName, Object[] args)
            throws NoSuchMethodException {
        for (Method method : type.getMethods()) {
            if (!method.getName().equals(methodName) || method.getParameterCount() != args.length) {
                continue;
            }
            if (matches(method.getParameterTypes(), args)) {
                return method;
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + methodName);
    }

    private boolean matches(Class<?>[] parameterTypes, Object[] args) {
        for (int i = 0; i < parameterTypes.length; i++) {
            if (args[i] == null) {
                continue;
            }
            Class<?> expected = wrap(parameterTypes[i]);
            if (!expected.isAssignableFrom(args[i].getClass())) {
                return false;
            }
        }
        return true;
    }

    private Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type;
    }

    private Optional<?> castOptional(Object value) {
        if (value instanceof Optional<?> optional) {
            return optional;
        }
        throw new IllegalStateException("WorldGit 返回值不是 Optional");
    }

    private boolean castBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        throw new IllegalStateException("WorldGit 返回值不是 boolean");
    }

    private int castInt(Object value) {
        if (value instanceof Integer number) {
            return number;
        }
        throw new IllegalStateException("分支坐标缺失或不是整数");
    }

    record EditDecision(boolean allowed, String message, Bounds bounds) {
        static EditDecision allow(Bounds bounds) {
            return new EditDecision(true, "", bounds);
        }

        static EditDecision deny(String message) {
            return new EditDecision(false, message, null);
        }

        boolean canPlace(int x, int y, int z) {
            return bounds != null && bounds.contains(x, y, z);
        }
    }

    record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }
    }
}
