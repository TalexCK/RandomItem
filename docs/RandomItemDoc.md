# RandomItem 开发者文档

RandomItem 会扫描服务端目录：

```text
plugins/RandomItem/scripts/
```

每个合法命名的 `.cpp` 文件都会变成一个 `/random` 子命令。

例如：

```text
plugins/RandomItem/scripts/tree.cpp
```

加载后对应：

```text
/random tree [args...]
```

## 管理命令

```text
/random reload
/random list
/random undo
/random <item> [args...]
```

- `/random reload`：重新扫描 `scripts/` 目录。
- `/random list`：列出已识别的 C++ 随机项。
- `/random undo`：撤销玩家最近一次随机生成。
- `/random <item>`：临时编译并运行 `<item>.cpp`，然后执行生成的 mcfunction。

## C++ 文件命名

文件名只能使用：

```text
a-z 0-9 _ -
```

示例：

```text
tree.cpp
cherry_tree.cpp
rock-01.cpp
```

## C++ 执行约定

插件每次执行 `/random <item>` 时都会：

1. 使用 `g++ -std=c++17 -O2` 编译对应 `.cpp`。
2. 在临时工作目录运行编译后的程序。
3. 读取该程序生成的 `.mcfunction`。
4. 以玩家看向方块上方为 `~ ~ ~` 原点应用方块。

插件会设置环境变量：

```text
RANDOMITEM_OUTPUT=/绝对路径/output.mcfunction
```

推荐 C++ 直接写这个路径。

示例：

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

如果没有写 `RANDOMITEM_OUTPUT`，插件会读取临时目录里最新的 `.mcfunction` 文件。

## 元数据注释

插件会在 `/random reload` 时读取 `.cpp` 顶部的格式化注释，用于命令参数默认值、
参数校验和 Tab 补全。

格式：

```cpp
// @randomitem description 随机生成一棵树
// @randomitem arg style enum default,cherry default 树类型
// @randomitem arg size int 5 31 9 生成空间尺寸
// @randomitem arg label string demo 标签文本
```

参数说明：

- `description <文本>`：随机项描述。
- `arg <name> enum <a,b,c> <default> <说明>`：枚举参数。
- `arg <name> int <min> <max> <default> <说明>`：整数参数。
- `arg <name> string <default> <说明>`：字符串参数。

如果玩家省略参数，插件会把默认值补齐后再传给 C++。

示例：

```cpp
// @randomitem arg style enum default,cherry default 树类型
// @randomitem arg size int 5 31 9 生成空间尺寸
```

对应命令：

```text
/random tree
/random tree cherry
/random tree cherry 11
```

C++ 收到的参数：

```text
/random tree            -> argv[1]="default", argv[2]="9"
/random tree cherry     -> argv[1]="cherry",  argv[2]="9"
/random tree cherry 11  -> argv[1]="cherry",  argv[2]="11"
```

仓库里也提供了一个可直接测试的示例：

```text
examples/tree.cpp
```

复制到服务端：

```text
plugins/RandomItem/scripts/tree.cpp
```

然后执行：

```text
/random reload
/random tree default 9
```

## 参数传递

玩家输入：

```text
/random tree cherry 9
```

C++ 收到：

```text
argv[1] = "cherry"
argv[2] = "9"
```

`argv[0]` 仍然是可执行文件路径。

## 当前支持的 mcfunction 语法

当前执行器只解析安全的 `setblock` 子集：

```text
setblock ~ ~ ~ minecraft:oak_log
setblock ~1 ~2 ~-1 oak_leaves[persistent=true]
```

要求：

- 坐标必须是整数相对坐标：`~`、`~1`、`~-2`
- 方块名可以带 `minecraft:`，也可以省略
- 支持方块状态，例如 `[persistent=true]`
- `#` 后面的内容视为注释

不支持：

```text
fill
summon
execute
scoreboard
绝对坐标
小数坐标
```

这些行会被跳过并计入提示中的“裁剪/跳过”数量。

## WorldGit 限制

执行随机项时仍然会检查：

- 主世界 `world` 严格禁止。
- 必须在 WorldGit 分支世界。
- 玩家必须能修改该分支。
- 分支状态必须是 `ACTIVE` 或 `REJECTED`。
- 超出 editable 区域的 setblock 会自动裁剪跳过。

## 超时

默认限制：

```text
编译超时：20 秒
运行超时：10 秒
```

超时会终止本次生成。

## 推荐开发流程

1. 把 `.cpp` 放进 `plugins/RandomItem/scripts/`。
2. 在游戏内执行 `/random reload`。
3. 执行 `/random list` 确认已识别。
4. 看向目标方块。
5. 执行 `/random <文件名不带.cpp> [args...]`。
6. 如果结果不满意，执行 `/random undo`。
