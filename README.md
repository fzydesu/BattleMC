# BattleMC 1.0.2-alpha1

进入单人存档，右键大厅操作墙中央的告示牌，或者按 **J** 打开对局菜单。开局和返回大厅都会清空背包，请先存好私人物品。要改快捷键，可以在游戏的按键设置里搜索 BattleMC。

## 从大厅开始

1. 点击模式切换大逃杀、死亡竞赛和爆破。用左右箭头选地图。
2. 单人直接点击「开始单人练习」。多人由每位玩家先选队，房主或独立服管理员点击「开始多人对局」。地图准备完成会自动倒计时。也可以提前加载地图，再等朋友加入。
3. 初始武器和拾取的枪械默认需要按 R 装填。靠近地面物资按右键或 F 拾取。物资重叠时按住 Alt 滚动切换选择。
4. 练习中按 J 选择「结束对局并回大厅」，再确认。多人对局正常结束后自动回大厅，房主也能提前结束全场。恢复期间请等待，之后即可选择新地图。

| 模式 | 玩法 |
| --- | --- |
| 大逃杀 | 空降搜集装备，跟随安全区移动。最后存活的队伍胜出。 |
| 死亡竞赛 | 默认 8 分钟，30 分获胜。阵亡后 3 秒重生。 |
| 爆破 | 恰好两队。跟随箭头前往 A 或 B 点，进攻方持续潜行 3 秒激活，防守方在 35 秒内持续潜行 5 秒解除。单人练习可连续完成两步。 |

练习提供单人自由体验，没有电脑对手。多人正常对局至少需要两支队伍。所有模式均为休闲对局。

## 好友联机

所有玩家使用相同版本与枪包。房主在 J 菜单选择「好友联机」，输入好友的 Java 游戏名，点击邀请，再点击开放房间。不要提前使用原版局域网菜单。局域网内使用房主的局域网地址，跨网时将穿透工具 TCP 目标设为 127.0.0.1:25566，再把分配的外部地址发给好友。语音按「查看端口」的 UDP 值单独映射。需要有效的多人联机账号。锁房会清空邀请并移出访客，退出存档才关闭房间。外部穿透工具也要关闭。

## 从安装包新装

已有独立版本及地图的玩家直接进入游戏。新安装需准备 Java 17、Minecraft Java 1.20.1、Forge 47.4.28 或 47.4.29、Python 3.10 及以上。使用独立游戏目录。安装程序从清单中的上游地址下载并校验模组及枪包。房主或服主另需从 [原作者](https://oldshoes.ca/) 获取 Broville v11.3 地图。压缩包未包含原图、Minecraft 客户端或公网中继服务。

在解压目录运行对应的一行。请将路径替换为实际的独立游戏目录和原图文件。

~~~powershell
# 房主或单人游玩
python scripts/install.py --side client --instance ".\BattleMC" --world-source ".\Broville_v11.3.zip"
# 仅加入好友房间
python scripts/install.py --side client --instance ".\BattleMC"
# 独立服务端
python scripts/install.py --side server --instance ".\BattleMC-Server" --world-source ".\Broville_v11.3.zip"
~~~

单人进入 Broville 存档即可。首次进入新安装的原图副本时会自动布置大厅。独立服请先阅读 Minecraft EULA，按服务端提示处理后运行 start.bat 或 run.sh。独立服开局需要管理员权限。

## 地图区域

保留 Broville 的 A–F 六座城市战区。仅在原图副本上安装，先备份自建内容。创建大厅及加载相应结构时会覆盖下列坐标范围内的方块和容器。

| 区域 | 尺寸 | 起点 | 终点 |
| --- | --- | --- | --- |
| 大厅 | 6 × 9 | 1214 68 804 | 1219 72 812 |
| 赤沙驿站 | 128 × 128 | 1536 64 640 | 1663 79 767 |
| 霓虹货港 | 160 × 160 | 1472 64 960 | 1631 79 1119 |
| 潮汐庭院 | 48 × 48 | 1408 64 800 | 1455 79 847 |

## 开发与扩展

| 文件 | 用途 |
| --- | --- |
| [开发者交接与分支指南](开发者交接与分支指南.md) | 架构、玩法生命周期、命令、地图接入、回归清单，以及 HugeMap、BFY、通用地图和 Bingo 的扩展方案 |
| [Forge 模组源码](mods/mcmap-terrain/) | 战区恢复、布点、缩圈、救援、观战、语音、HUD 和拾取 |
| [大厅数据包](datapacks/mcmap-lobby/) | 告示牌、选队、A–F 战区和加载流程 |
| [物资数据包](datapacks/mcmap-b-loot/) | 物资表、调试工具和人工物资点 |
| [自定义枪池](datapacks/mcmap-weapon-pool/) · [编辑器](server/Broville-Forge-1.20.1/TaCZ-Loot-Editor.html) | S/A/B/C 档和权重。在浏览器中打开编辑器即可导出数据包 |
| [默认配置](config/) · [服务端模板](server/Broville-Forge-1.20.1/) | 物品参数、文案、击杀图标、指南针、语音和开服脚本 |

## 构建

在仓库根目录构建模组和安装包。

~~~powershell
python -B scripts/build_datapacks.py
.\mods\mcmap-terrain\gradlew.bat -p mods/mcmap-terrain build
python -B scripts/package_release.py
~~~

Minecraft、Forge、Broville 和第三方模组由各上游项目提供，分别遵循各自的发行条款。 [Minecraft 使用指南](https://www.minecraft.net/en-us/usage-guidelines)
