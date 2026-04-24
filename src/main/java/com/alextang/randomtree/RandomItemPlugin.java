package com.alextang.randomtree;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.command.defaults.BukkitCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class RandomItemPlugin extends JavaPlugin implements TabExecutor {
    private static final int TARGET_DISTANCE = 128;
    private static final Duration COMPILE_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration RUN_TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern SCRIPT_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final Pattern SETBLOCK = Pattern.compile(
            "^setblock\\s+(~[-+]?\\d*)\\s+(~[-+]?\\d*)\\s+(~[-+]?\\d*)\\s+(\\S+)(?:\\s+\\S+)?\\s*$",
            Pattern.CASE_INSENSITIVE
    );
    private static final String METADATA_PREFIX = "// @randomitem ";

    private final WorldGitAccess worldGitAccess = new WorldGitAccess(this);
    private final Map<UUID, Deque<UndoEntry>> undoHistory = new HashMap<>();
    private final Map<String, RandomScript> scripts = new LinkedHashMap<>();

    private Path scriptsDirectory;
    private Path workDirectory;

    @Override
    public void onEnable() {
        Path dataDirectory = getDataFolder().toPath().toAbsolutePath().normalize();
        scriptsDirectory = dataDirectory.resolve("scripts");
        workDirectory = dataDirectory.resolve("work");
        createRuntimeDirectories();
        reloadScripts();

        var command = getCommand("random");
        if (command == null) {
            throw new IllegalStateException("Command /random is not defined in plugin.yml");
        }
        command.setExecutor(this);
        command.setTabCompleter(this);
        registerRootRandomCommand();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            sender.sendMessage(usage());
            return true;
        }

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if (subcommand.equals("reload")) {
            if (!sender.hasPermission("randomitem.reload")) {
                sender.sendMessage("你没有权限执行该命令。");
                return true;
            }
            reloadScripts();
            sender.sendMessage("已加载随机项: " + scriptListText());
            return true;
        }
        if (subcommand.equals("list")) {
            sender.sendMessage("可用随机项: " + scriptListText());
            return true;
        }
        if (subcommand.equals("undo")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("该命令只能由玩家执行。");
                return true;
            }
            undoLast(player);
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("该命令只能由玩家执行。");
            return true;
        }
        if (!sender.hasPermission("randomitem.use")) {
            sender.sendMessage("你没有权限执行该命令。");
            return true;
        }

        RandomScript script = scripts.get(subcommand);
        if (script == null) {
            player.sendMessage("未知随机项: " + subcommand + "。输入 /random list 查看。");
            return true;
        }

        String[] rawScriptArgs = new String[Math.max(0, args.length - 1)];
        System.arraycopy(args, 1, rawScriptArgs, 0, rawScriptArgs.length);
        ArgumentResult argumentResult = buildScriptArgs(script, rawScriptArgs);
        if (!argumentResult.success()) {
            player.sendMessage(argumentResult.message());
            player.sendMessage(scriptUsage(script));
            return true;
        }
        runScriptForPlayer(player, script, argumentResult.args());
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender,
                                                @NotNull Command command,
                                                @NotNull String label,
                                                @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> candidates = new ArrayList<>(scripts.keySet());
            candidates.add("list");
            candidates.add("reload");
            candidates.add("undo");
            return candidates.stream()
                    .filter(value -> value.startsWith(prefix))
                    .sorted()
                    .toList();
        }
        RandomScript script = scripts.get(args[0].toLowerCase(Locale.ROOT));
        if (script != null) {
            int argumentIndex = args.length - 2;
            if (argumentIndex >= 0 && argumentIndex < script.arguments().size()) {
                String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
                return suggestionsFor(script.arguments().get(argumentIndex)).stream()
                        .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix))
                        .toList();
            }
        }
        return List.of();
    }

    private void createRuntimeDirectories() {
        try {
            Files.createDirectories(scriptsDirectory);
            Files.createDirectories(workDirectory);
        } catch (IOException exception) {
            throw new IllegalStateException("无法创建 RandomItem 运行目录", exception);
        }
    }

    private void reloadScripts() {
        Map<String, RandomScript> loadedScripts = new LinkedHashMap<>();
        try (var stream = Files.list(scriptsDirectory)) {
            stream.filter(path -> path.getFileName().toString().endsWith(".cpp"))
                    .sorted()
                    .forEach(path -> {
                        String fileName = path.getFileName().toString();
                        String name = fileName.substring(0, fileName.length() - ".cpp".length())
                                .toLowerCase(Locale.ROOT);
                        if (!SCRIPT_NAME.matcher(name).matches()) {
                            getLogger().warning("跳过非法脚本名: " + fileName);
                            return;
                        }
                        loadedScripts.put(name, loadScript(name, path.toAbsolutePath().normalize()));
                    });
        } catch (IOException exception) {
            getLogger().warning("扫描 scripts 目录失败: " + exception.getMessage());
        }
        scripts.clear();
        scripts.putAll(loadedScripts);
    }

    private RandomScript loadScript(String name, Path source) {
        String description = "";
        List<ScriptArgument> arguments = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(source, StandardCharsets.UTF_8)) {
                String trimmed = line.strip();
                if (!trimmed.startsWith(METADATA_PREFIX)) {
                    continue;
                }
                String metadata = trimmed.substring(METADATA_PREFIX.length()).strip();
                if (metadata.startsWith("description ")) {
                    description = metadata.substring("description ".length()).strip();
                    continue;
                }
                if (metadata.startsWith("arg ")) {
                    parseArgument(metadata.substring("arg ".length()).strip())
                            .ifPresent(arguments::add);
                }
            }
        } catch (IOException exception) {
            getLogger().warning("读取脚本元数据失败: " + source.getFileName() + " - " + exception.getMessage());
        }
        return new RandomScript(name, source, description, List.copyOf(arguments));
    }

    private Optional<ScriptArgument> parseArgument(String metadata) {
        String[] parts = metadata.split("\\s+", 6);
        if (parts.length < 4) {
            return Optional.empty();
        }

        String name = parts[0].toLowerCase(Locale.ROOT);
        String type = parts[1].toLowerCase(Locale.ROOT);
        if (!SCRIPT_NAME.matcher(name).matches()) {
            return Optional.empty();
        }

        if (type.equals("enum")) {
            List<String> choices = List.of(parts[2].split(","));
            String defaultValue = parts[3];
            String description = parts.length >= 5 ? parts[4] : "";
            return Optional.of(new ScriptArgument(name, ArgumentType.ENUM, defaultValue, 0, 0,
                    choices, description));
        }
        if (type.equals("int") && parts.length >= 5) {
            try {
                int min = Integer.parseInt(parts[2]);
                int max = Integer.parseInt(parts[3]);
                String defaultValue = parts[4];
                String description = parts.length >= 6 ? parts[5] : "";
                return Optional.of(new ScriptArgument(name, ArgumentType.INT, defaultValue, min, max,
                        List.of(), description));
            } catch (NumberFormatException exception) {
                return Optional.empty();
            }
        }
        if (type.equals("string")) {
            String defaultValue = parts[2];
            String description = parts.length >= 4 ? parts[3] : "";
            return Optional.of(new ScriptArgument(name, ArgumentType.STRING, defaultValue, 0, 0,
                    List.of(), description));
        }
        return Optional.empty();
    }

    private String scriptListText() {
        if (scripts.isEmpty()) {
            return "无";
        }
        return String.join(", ", scripts.keySet());
    }

    private ArgumentResult buildScriptArgs(RandomScript script, String[] rawArgs) {
        if (script.arguments().isEmpty()) {
            return ArgumentResult.success(rawArgs);
        }
        if (rawArgs.length > script.arguments().size()) {
            return ArgumentResult.failure("参数过多。");
        }

        List<String> result = new ArrayList<>();
        for (int i = 0; i < script.arguments().size(); i++) {
            ScriptArgument argument = script.arguments().get(i);
            String value = i < rawArgs.length ? rawArgs[i] : argument.defaultValue();
            Optional<String> error = validateArgument(argument, value);
            if (error.isPresent()) {
                return ArgumentResult.failure(error.get());
            }
            result.add(value);
        }
        return ArgumentResult.success(result.toArray(String[]::new));
    }

    private Optional<String> validateArgument(ScriptArgument argument, String value) {
        return switch (argument.type()) {
            case ENUM -> argument.choices().contains(value)
                    ? Optional.empty()
                    : Optional.of("参数 " + argument.name() + " 必须是: " + String.join(", ", argument.choices()));
            case INT -> {
                try {
                    int parsed = Integer.parseInt(value);
                    if (parsed < argument.min() || parsed > argument.max()) {
                        yield Optional.of("参数 " + argument.name() + " 必须在 "
                                + argument.min() + "-" + argument.max() + " 之间。");
                    }
                    yield Optional.empty();
                } catch (NumberFormatException exception) {
                    yield Optional.of("参数 " + argument.name() + " 必须是整数。");
                }
            }
            case STRING -> value.isBlank()
                    ? Optional.of("参数 " + argument.name() + " 不能为空。")
                    : Optional.empty();
        };
    }

    private List<String> suggestionsFor(ScriptArgument argument) {
        return switch (argument.type()) {
            case ENUM -> argument.choices();
            case INT -> List.of(argument.defaultValue(), String.valueOf(argument.min()), String.valueOf(argument.max()));
            case STRING -> argument.defaultValue().isBlank() ? List.of() : List.of(argument.defaultValue());
        };
    }

    private String scriptUsage(RandomScript script) {
        if (script.arguments().isEmpty()) {
            return "用法：/random " + script.name();
        }
        StringBuilder builder = new StringBuilder("用法：/random ").append(script.name());
        for (ScriptArgument argument : script.arguments()) {
            builder.append(" <").append(argument.name()).append("=");
            if (argument.type() == ArgumentType.ENUM) {
                builder.append(String.join("|", argument.choices()));
            } else if (argument.type() == ArgumentType.INT) {
                builder.append(argument.min()).append("-").append(argument.max());
            } else {
                builder.append("text");
            }
            builder.append(",默认").append(argument.defaultValue()).append(">");
        }
        return builder.toString();
    }

    private void runScriptForPlayer(Player player, RandomScript script, String[] scriptArgs) {
        Block target = player.getTargetBlockExact(TARGET_DISTANCE, FluidCollisionMode.NEVER);
        if (target == null || target.getType().isAir()) {
            player.sendMessage("请看向一个可放置随机项的方块。");
            return;
        }

        Location origin = target.getLocation().add(0, 1, 0);
        World world = origin.getWorld();
        WorldGitAccess.EditDecision editDecision = worldGitAccess.canEditWorld(player, world);
        if (!editDecision.allowed()) {
            player.sendMessage(editDecision.message());
            return;
        }

        player.sendMessage("正在生成随机项 " + script.name() + "...");
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            ScriptResult scriptResult = compileAndRun(script, scriptArgs);
            Bukkit.getScheduler().runTask(this, () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (!scriptResult.success()) {
                    player.sendMessage(scriptResult.message());
                    return;
                }

                WorldGitAccess.EditDecision latestDecision = worldGitAccess.canEditWorld(player, world);
                if (!latestDecision.allowed()) {
                    player.sendMessage(latestDecision.message());
                    return;
                }

                ApplyResult applyResult = applyMcfunction(origin, scriptResult.lines(), latestDecision);
                if (applyResult.changedStates().isEmpty()) {
                    player.sendMessage("随机项没有放置任何方块。");
                    return;
                }
                pushUndo(player, applyResult.changedStates());
                String suffix = applyResult.skippedLines() > 0
                        ? "，裁剪/跳过 " + applyResult.skippedLines() + " 行"
                        : "";
                player.sendMessage("已生成随机项 " + script.name() + suffix + "。");
            });
        });
    }

    private ScriptResult compileAndRun(RandomScript script, String[] args) {
        Path runDirectory = workDirectory.resolve(script.name() + "-" + System.nanoTime());
        Path executable = runDirectory.resolve(script.name());
        Path output = runDirectory.resolve("output.mcfunction");
        try {
            Files.createDirectories(runDirectory);

            ProcessResult compileResult = runProcess(
                    List.of("g++", "-std=c++17", "-O2",
                            script.source().toAbsolutePath().normalize().toString(),
                            "-o", executable.toString()),
                    runDirectory,
                    COMPILE_TIMEOUT
            );
            if (compileResult.exitCode() != 0) {
                return ScriptResult.failure("C++ 编译失败: " + trimProcessOutput(compileResult.output()));
            }

            List<String> command = new ArrayList<>();
            command.add(executable.toString());
            command.addAll(List.of(args));
            ProcessResult runResult = runProcess(command, runDirectory, RUN_TIMEOUT, Map.of(
                    "RANDOMITEM_OUTPUT", output.toString()
            ));
            if (runResult.exitCode() != 0) {
                return ScriptResult.failure("C++ 执行失败: " + trimProcessOutput(runResult.output()));
            }

            Optional<Path> mcfunction = findMcfunction(runDirectory, output);
            if (mcfunction.isEmpty()) {
                return ScriptResult.failure("C++ 没有生成 .mcfunction 文件。");
            }
            return ScriptResult.success(Files.readAllLines(mcfunction.get(), StandardCharsets.UTF_8));
        } catch (IOException | InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ScriptResult.failure("执行 C++ 时发生异常: " + exception.getMessage());
        }
    }

    private ProcessResult runProcess(List<String> command, Path directory, Duration timeout)
            throws IOException, InterruptedException {
        return runProcess(command, directory, timeout, Map.of());
    }

    private ProcessResult runProcess(List<String> command, Path directory, Duration timeout,
                                     Map<String, String> environment)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(directory.toFile());
        builder.redirectErrorStream(true);
        Path outputFile = Files.createTempFile(directory, "process-", ".log");
        builder.redirectOutput(outputFile.toFile());
        builder.environment().putAll(environment);
        Process process = builder.start();
        boolean completed = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        String output = Files.readString(outputFile, StandardCharsets.UTF_8);
        if (!completed) {
            process.destroyForcibly();
            return new ProcessResult(-1, "进程超时。\n" + output);
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private Optional<Path> findMcfunction(Path runDirectory, Path preferredOutput) throws IOException {
        if (Files.isRegularFile(preferredOutput)) {
            return Optional.of(preferredOutput);
        }
        try (var stream = Files.list(runDirectory)) {
            return stream.filter(path -> path.getFileName().toString().endsWith(".mcfunction"))
                    .max(Comparator.comparingLong(this::lastModifiedSafe));
        }
    }

    private long lastModifiedSafe(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException exception) {
            return Long.MIN_VALUE;
        }
    }

    private String trimProcessOutput(String output) {
        String normalized = output == null ? "" : output.strip();
        if (normalized.length() <= 500) {
            return normalized.isEmpty() ? "无输出" : normalized;
        }
        return normalized.substring(0, 500) + "...";
    }

    private ApplyResult applyMcfunction(Location origin, List<String> lines,
                                        WorldGitAccess.EditDecision editDecision) {
        World world = origin.getWorld();
        if (world == null) {
            return new ApplyResult(List.of(), lines.size());
        }

        int baseX = origin.getBlockX();
        int baseY = origin.getBlockY();
        int baseZ = origin.getBlockZ();
        int skipped = 0;
        List<BlockState> changedStates = new ArrayList<>();

        for (String rawLine : lines) {
            String line = stripComment(rawLine).strip();
            if (line.isEmpty()) {
                continue;
            }
            ParsedSetBlock parsed = parseSetBlock(line);
            if (parsed == null) {
                skipped++;
                continue;
            }

            int x = baseX + parsed.dx();
            int y = baseY + parsed.dy();
            int z = baseZ + parsed.dz();
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !editDecision.canPlace(x, y, z)) {
                skipped++;
                continue;
            }

            Block block = world.getBlockAt(x, y, z);
            BlockData blockData;
            try {
                blockData = Bukkit.createBlockData(parsed.blockData());
            } catch (IllegalArgumentException exception) {
                skipped++;
                continue;
            }
            changedStates.add(block.getState());
            block.setBlockData(blockData, false);
        }
        return new ApplyResult(changedStates, skipped);
    }

    private String stripComment(String line) {
        int commentIndex = line.indexOf('#');
        return commentIndex >= 0 ? line.substring(0, commentIndex) : line;
    }

    private ParsedSetBlock parseSetBlock(String line) {
        Matcher matcher = SETBLOCK.matcher(line);
        if (!matcher.matches()) {
            return null;
        }
        Integer dx = parseRelativeCoordinate(matcher.group(1));
        Integer dy = parseRelativeCoordinate(matcher.group(2));
        Integer dz = parseRelativeCoordinate(matcher.group(3));
        if (dx == null || dy == null || dz == null) {
            return null;
        }
        return new ParsedSetBlock(dx, dy, dz, normalizeBlockData(matcher.group(4)));
    }

    private Integer parseRelativeCoordinate(String token) {
        if (!token.startsWith("~")) {
            return null;
        }
        String value = token.substring(1);
        if (value.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String normalizeBlockData(String blockData) {
        if (blockData.contains(":")) {
            return blockData;
        }
        int stateStart = blockData.indexOf('[');
        if (stateStart < 0) {
            return "minecraft:" + blockData;
        }
        return "minecraft:" + blockData.substring(0, stateStart) + blockData.substring(stateStart);
    }

    private void pushUndo(Player player, List<BlockState> states) {
        Deque<UndoEntry> history = undoHistory.computeIfAbsent(player.getUniqueId(), ignored -> new ArrayDeque<>());
        history.push(new UndoEntry(states));
        while (history.size() > 10) {
            history.removeLast();
        }
    }

    private void undoLast(Player player) {
        Deque<UndoEntry> history = undoHistory.get(player.getUniqueId());
        if (history == null || history.isEmpty()) {
            player.sendMessage("没有可撤销的随机项。");
            return;
        }

        UndoEntry entry = history.peek();
        World world = entry.world();
        if (world == null) {
            player.sendMessage("上一次生成所在世界已不可用，无法撤销。");
            return;
        }
        if (!player.getWorld().equals(world)) {
            player.sendMessage("请回到上一次生成随机项的世界后再撤销。");
            return;
        }

        WorldGitAccess.EditDecision editDecision = worldGitAccess.canEditWorld(player, world);
        if (!editDecision.allowed()) {
            player.sendMessage(editDecision.message());
            return;
        }
        if (!entry.allInside(editDecision)) {
            player.sendMessage("上一次生成的位置已不完全属于你的可编辑区域，无法撤销。");
            return;
        }

        history.pop();
        entry.restore();
        player.sendMessage("已撤销上一项随机生成。");
    }

    private void registerRootRandomCommand() {
        CommandMap commandMap = Bukkit.getCommandMap();
        Command existing = commandMap.getCommand("random");
        if (existing != null) {
            existing.unregister(commandMap);
        }

        commandMap.getKnownCommands().remove("random");
        commandMap.getKnownCommands().remove("randomitem:random");

        BukkitCommand rootCommand = new BukkitCommand(
                "random",
                "执行动态 C++ 随机生成项。",
                "/random <item> [args] | /random reload | /random undo",
                List.of()
        ) {
            {
                setPermission("randomitem.use");
            }

            @Override
            public boolean execute(@NotNull CommandSender sender,
                                   @NotNull String commandLabel,
                                   @NotNull String[] args) {
                return RandomItemPlugin.this.onCommand(sender, this, commandLabel, args);
            }

            @Override
            public @NotNull List<String> tabComplete(@NotNull CommandSender sender,
                                                     @NotNull String alias,
                                                     @NotNull String[] args)
                    throws IllegalArgumentException {
                List<String> completions = RandomItemPlugin.this.onTabComplete(sender, this, alias, args);
                return completions == null ? List.of() : completions;
            }
        };

        boolean registered = commandMap.register("randomitem", rootCommand);
        if (!registered) {
            getLogger().warning("根命令 /random 注册失败，可能仍需使用 /randomitem:random。");
        }
    }

    private String usage() {
        return "用法：/random <item> [args]、/random list、/random reload、/random undo";
    }

    private record RandomScript(String name, Path source, String description, List<ScriptArgument> arguments) {
    }

    private enum ArgumentType {
        ENUM,
        INT,
        STRING
    }

    private record ScriptArgument(
            String name,
            ArgumentType type,
            String defaultValue,
            int min,
            int max,
            List<String> choices,
            String description
    ) {
    }

    private record ArgumentResult(boolean success, String[] args, String message) {
        static ArgumentResult success(String[] args) {
            return new ArgumentResult(true, args, "");
        }

        static ArgumentResult failure(String message) {
            return new ArgumentResult(false, new String[0], message);
        }
    }

    private record ProcessResult(int exitCode, String output) {
    }

    private record ScriptResult(boolean success, List<String> lines, String message) {
        static ScriptResult success(List<String> lines) {
            return new ScriptResult(true, lines, "");
        }

        static ScriptResult failure(String message) {
            return new ScriptResult(false, List.of(), message);
        }
    }

    private record ParsedSetBlock(int dx, int dy, int dz, String blockData) {
    }

    private record ApplyResult(List<BlockState> changedStates, int skippedLines) {
    }

    private record UndoEntry(List<BlockState> states) {
        World world() {
            return states.isEmpty() ? null : states.getFirst().getWorld();
        }

        boolean allInside(WorldGitAccess.EditDecision editDecision) {
            for (BlockState state : states) {
                if (!editDecision.canPlace(state.getX(), state.getY(), state.getZ())) {
                    return false;
                }
            }
            return true;
        }

        void restore() {
            for (int i = states.size() - 1; i >= 0; i--) {
                states.get(i).update(true, false);
            }
        }
    }
}
