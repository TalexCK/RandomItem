# RandomItem

RandomItem 是一个 Paper 服务端插件，用于通过动态 C++ 脚本生成 Minecraft 随机内容。

插件会把 `plugins/RandomItem/scripts/` 目录下的每个合法 `.cpp` 文件注册为
`/random <item>` 子命令。玩家执行命令时，插件会临时编译并运行对应 C++ 程序，
读取它生成的 `.mcfunction`，再把安全的 `setblock` 指令应用到玩家看向方块的上方。

## 功能特性

- 使用 C++ 编写随机生成逻辑。
- 支持脚本热加载，无需重新打包插件。
- 支持脚本元数据，用于参数默认值、参数校验和 Tab 补全。
- 只执行安全的 `setblock` 子集，避免脚本直接执行任意 Minecraft 命令。
- 接入 WorldGit，限制只能在可编辑分支世界中生成内容。
- 支持 `/random undo` 撤销玩家最近一次生成。

## 运行环境

- Java 21
- Paper API `1.21.11`
- Maven 3.x
- 服务端运行环境需要可执行 `g++`
- WorldGit 插件

> `plugin.yml` 中 WorldGit 是 softdepend，但当前实现会在生成前校验 WorldGit。
> 未安装或未启用 WorldGit 时，随机项生成会被拒绝。

## 构建

```bash
mvn package
```

构建产物位于：

```text
target/RandomItem-1.0.0.jar
```

## 安装

1. 将 `target/RandomItem-1.0.0.jar` 放入服务端 `plugins/` 目录。
2. 确认服务端机器已安装 `g++`。
3. 启动或重启 Paper 服务端。
4. 插件会自动创建运行目录：

```text
plugins/RandomItem/scripts/
plugins/RandomItem/work/
```

5. 将 C++ 随机项脚本放入 `plugins/RandomItem/scripts/`。
6. 在游戏内执行：

```text
/random reload
/random list
```

## 命令

```text
/random list
/random reload
/random undo
/random <item> [args...]
```

- `/random list`：列出当前已加载的随机项。
- `/random reload`：重新扫描 `scripts/` 目录。
- `/random undo`：撤销玩家最近一次随机生成。
- `/random <item> [args...]`：编译并运行 `<item>.cpp`，然后应用生成结果。

## 权限

- `randomitem.use`：允许使用 `/random`，默认所有玩家可用。
- `randomitem.reload`：允许执行 `/random reload`，默认 OP 可用。

## 脚本命名

脚本文件必须放在：

```text
plugins/RandomItem/scripts/
```

文件名只允许使用：

```text
a-z 0-9 _ -
```

示例：

```text
tree.cpp
cherry_tree.cpp
rock-01.cpp
```

加载后对应命令：

```text
/random tree
/random cherry_tree
/random rock-01
```

## C++ 脚本约定

每次执行 `/random <item>` 时，插件会：

1. 使用 `g++ -std=c++17 -O2` 编译对应 `.cpp` 文件。
2. 在临时工作目录运行编译后的程序。
3. 注入环境变量 `RANDOMITEM_OUTPUT`。
4. 读取 C++ 程序生成的 `.mcfunction` 文件。
5. 以玩家看向方块上方为 `~ ~ ~` 原点应用方块。

C++ 程序推荐直接写入 `RANDOMITEM_OUTPUT` 指向的路径：

```cpp
#include <cstdlib>
#include <fstream>

int main(int argc, char** argv) {
    const char* output = std::getenv("RANDOMITEM_OUTPUT");
    std::ofstream file(output ? output : "output.mcfunction");

    file << "setblock ~ ~ ~ oak_log\n";
    file << "setblock ~ ~1 ~ oak_leaves[persistent=true]\n";
    return 0;
}
```

如果没有写入 `RANDOMITEM_OUTPUT`，插件会尝试读取临时目录中最新的
`.mcfunction` 文件。

## 脚本元数据

插件会在 `/random reload` 时读取 `.cpp` 顶部的元数据注释：

```cpp
// @randomitem description 随机生成一棵树
// @randomitem arg style enum default,cherry default 树类型
// @randomitem arg size int 5 31 9 生成空间尺寸
// @randomitem arg label string demo 标签文本
```

支持的元数据：

- `description <文本>`：随机项描述。
- `arg <name> enum <a,b,c> <default> <说明>`：枚举参数。
- `arg <name> int <min> <max> <default> <说明>`：整数参数。
- `arg <name> string <default> <说明>`：字符串参数。

如果玩家省略参数，插件会使用元数据中的默认值补齐后再传给 C++。

示例：

```cpp
// @randomitem arg style enum default,cherry default 树类型
// @randomitem arg size int 5 31 9 生成空间尺寸
```

对应命令与 C++ 参数：

```text
/random tree            -> argv[1]="default", argv[2]="9"
/random tree cherry     -> argv[1]="cherry",  argv[2]="9"
/random tree cherry 11  -> argv[1]="cherry",  argv[2]="11"
```

## mcfunction 支持范围

当前只解析安全的 `setblock` 子集：

```text
setblock ~ ~ ~ minecraft:oak_log
setblock ~1 ~2 ~-1 oak_leaves[persistent=true]
```

规则：

- 坐标必须是整数相对坐标：`~`、`~1`、`~-2`。
- 方块名可以带 `minecraft:`，也可以省略。
- 支持方块状态，例如 `[persistent=true]`。
- `#` 后面的内容会被当作注释。

不支持的指令会被跳过：

```text
fill
summon
execute
scoreboard
绝对坐标
小数坐标
```

## WorldGit 安全限制

生成随机项前，插件会进行以下检查：

- 严格禁止在主世界 `world` 生成。
- 必须处于 WorldGit 分支世界。
- 玩家必须拥有该分支的修改权限。
- 分支状态必须是 `ACTIVE` 或 `REJECTED`。
- 超出分支可编辑区域的 `setblock` 会被裁剪跳过。

撤销时也会重新校验 WorldGit 权限和可编辑区域。

## 超时限制

- C++ 编译超时：20 秒。
- C++ 运行超时：10 秒。

超时后本次生成会失败，进程会被终止。

## 示例脚本

仓库提供了一个示例：

```text
examples/tree.cpp
```

使用方式：

1. 复制到服务端脚本目录：

```text
plugins/RandomItem/scripts/tree.cpp
```

2. 在游戏内重新加载：

```text
/random reload
```

3. 看向目标方块，执行：

```text
/random tree default 9
```

## 开发建议

1. 在 `examples/` 中开发或保存脚本模板。
2. 将稳定脚本复制到服务端 `plugins/RandomItem/scripts/`。
3. 执行 `/random reload`。
4. 执行 `/random list` 确认脚本已加载。
5. 看向目标方块并执行 `/random <item> [args...]`。
6. 如果结果不符合预期，执行 `/random undo`。

更多脚本格式细节可参考 `docs/RandomItemDoc.md`。
