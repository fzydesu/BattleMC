# BattleMC 1.1 Beta 1

[1.1 Beta 1 联机与排位说明](1.1-Beta-1.md) · [下载测试版](https://github.com/fzydesu/BattleMC/releases/tag/v1.1-beta.1)

新增玩家邀请房、内网穿透辅助脚本、独立服月度定级与两张结构地图。客户端与服务端请同步升级。另见 [Alpha 3 模式与性能说明](1.1-Alpha-3.md)、 [Alpha 2 制图与升级说明](1.1-Alpha-2.md) 和 [Alpha 1 核心配置](1.1-Alpha-1.md)。

BattleMC 是基于 Minecraft Java 1.20.1、Forge 和 TaCZ 的团队对战项目，支持大逃杀、团队死亡竞赛和单回合爆破。首张地图使用 Oldshoes 制作的 Broville v11.3。大逃杀中，玩家在大厅选队，按队从空中投放，在城市内搜集地面物资、箱子和空投，随着安全区收缩决出最后存活的队伍。

| 组件 | 当前版本 |
| --- | --- |
| 客户端 | 1.1 Beta 1 |
| 服务端 | 1.1 Beta 1 |
| BattleMC Forge 模组 | 1.1-beta.1 |
| Minecraft / Forge / Java | 1.20.1 / 47.4.28 / 17 |

## 安装与联机

1. 解压 `BattleMC-Install-1.1-beta.1.zip`，或按下方构建说明从源码生成安装包。准备 Python 3.10+ 和 Java 17。安装程序从各项目的发行源下载固定版本的 TaCZ、CIB:R、Arcana、LesRaisins Tactical、Kotlin for Forge、Simple Voice Chat、GD656 击杀图标和客户端 Advanced Compass，并校验 SHA-256。 [依赖清单](scripts/dependencies.json)
2. 多人联机的每位玩家先在启动器安装 Forge 47.4.28，给它设置独立的游戏目录。运行下面的客户端命令，使用同一个目录。在已有服务器上游玩的客户端只需要这一步。 [Forge 下载](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html)
3. 开服或单机测试时，从作者页面下载 **Broville v11.3**。把 ZIP 的路径交给安装程序，也可以传入解压后含 `level.dat` 的地图目录。 [Broville 作者与地图下载](https://oldshoes.ca/)

~~~powershell
# 客户端
python scripts/install.py --side client --instance ".\BattleMC-Client"

# 独立服务器
python scripts/install.py --side server --instance ".\BattleMC-Server" --world-source ".\Broville_v11.3.zip"

# 单机测试客户端
python scripts/install.py --side client --instance ".\BattleMC-Solo" --world-source ".\Broville_v11.3.zip"
~~~

在 Linux 上可使用 `python3` 和相应的目录路径。可将上游文件放入 `.download-cache/`，用清单中的目标文件名命名，并通过 `--cache` 指定其他缓存目录。Java 需要能通过 `JAVA_HOME` 或命令行找到。服务端在同目录运行 `start.bat` 或 `sh run.sh nogui`，第一次启动时按 Mojang 的说明处理 `eula.txt` 后重启。联机默认用 TCP 25565，语音用 UDP 24454。 [开服说明](server/Broville-Forge-1.20.1/开服说明.md) · [Minecraft EULA](https://www.minecraft.net/en-us/eula)

### 初始化原版 Broville 地图

需要三张附加地图时，先核对 [地图坐标](1.1-Beta-1.md)，再给带地图的安装命令追加 `--beta-maps`。

在新安装的存档副本中，以管理员身份按顺序执行以下命令。第一次传送后等附近区块加载。初始化会在大厅坐标上修建平台和告示牌，并设置出生点。已经布置好大厅的旧版 BattleMC 存档可直接使用原大厅。

~~~text
/datapack list enabled
/gamemode creative
/tp @s 1216 95 808
/function mcmap_lobby:setup_broville
/tp @s 1216 69 808
/gamemode adventure
~~~

右键告示牌选择地图并加载。加载完成后，单人验证使用 `/mcmap round test_start` 和 `/mcmap round test_end`。正式局让玩家从告示牌选队，至少两支队有在线成员，然后点击开始。大厅语音公开，独立服务端开局后自动按队分组。

## 开发与扩展

| 文件 | 用途 |
| --- | --- |
| [开发者交接与分支指南](开发者交接与分支指南.md) | 架构、玩法生命周期、命令、地图接入、回归清单，以及 HugeMap、BFY、通用地图和 Bingo 的扩展方案 |
| [Forge 模组源码](mods/mcmap-terrain/) | 战区恢复、布点、缩圈、救援、观战、语音、HUD 和拾取 |
| [大厅数据包](datapacks/mcmap-lobby/) | 告示牌、选队、A–F 战区和加载流程 |
| [物资数据包](datapacks/mcmap-b-loot/) | 物资表、调试工具和人工物资点 |
| [自定义枪池](datapacks/mcmap-weapon-pool/) · [编辑器](server/Broville-Forge-1.20.1/TaCZ-Loot-Editor.html) | S/A/B/C 档和权重。在浏览器中打开编辑器即可导出数据包 |
| [默认配置](config/) · [服务端模板](server/Broville-Forge-1.20.1/) | 物品参数、文案、击杀图标、指南针、语音和开服脚本 |

从仓库根目录使用 JDK 17 构建。

~~~powershell
.\mods\mcmap-terrain\gradlew.bat -p .\mods\mcmap-terrain build
~~~

Linux 使用 `bash mods/mcmap-terrain/gradlew -p mods/mcmap-terrain build`。产物位于 `mods/mcmap-terrain/build/libs/`。Maven、Forge 和 Gradle 在首次构建时会下载开发依赖。修改数据包后运行 `python scripts/build_datapacks.py` 重新生成安装用 ZIP，运行 `python scripts/package_release.py` 生成安装包。现有地图及数据包继续使用 `mcmap_terrain` 模组 ID 和 `mcmap` 等命令或数据标识。

Minecraft、Forge、Broville 和第三方模组由各上游项目提供，分别遵循各自的发行条款。 [Minecraft 使用指南](https://www.minecraft.net/en-us/usage-guidelines)
