# BattleMC 1.0.2-alpha2

[下载客户端与服务端安装包](https://github.com/fzydesu/BattleMC/releases/download/v1.0.2-alpha2/BattleMC-Install-1.0.2-alpha2.zip) · [下载完整 Broville 地图](https://github.com/fzydesu/BattleMC/releases/download/v1.0.2-alpha2/BattleMC-Broville-1.0.2-alpha2.zip) · [更新说明](https://github.com/fzydesu/BattleMC/releases/tag/v1.0.2-alpha2)

**本版死亡竞赛为个人赛。** 无需选队，所有其他参赛者都是对手。每次有效击杀立即随机换枪并补充对应弹药。多人游戏请同步更新房主、服务端和所有玩家的模组。

按 **J → 选图**，或右键大厅的「选择地图」告示牌。顶部可以直接选地区，左边点地图，右边查看北向上的实景俯视图及尺寸。点「确认选用」后再开局，预览时不会加载地图。「经典 · 节日」包含城市 A–F 和五张结构图，其中包括霜天巨树和冬日集市。其余十个地区共 128 个矩形战区，编号与矩形选址图一致。

进入单人存档，右键大厅操作墙中央的告示牌，或者按 **J** 打开对局菜单。开局和返回大厅都会清空背包，请先存好私人物品。要改快捷键，可以在游戏的按键设置里搜索 BattleMC。

## 从大厅开始

1. 点击模式切换大逃杀、死亡竞赛和爆破。点击「选图」查看预览并确认地图。
2. 单人直接点击「开始单人练习」。多人死亡竞赛可直接开始，大逃杀和爆破需先选队。房主或独立服管理员点击「开始多人对局」。地图准备完成会自动倒计时。也可以提前加载地图，再等朋友加入。
3. 死亡竞赛发放的弹匣式武器已装弹，其他模式或地上拾取的空枪按 R 装填。靠近地面物资按右键或 F 拾取。物资重叠时按住 Alt 滚动切换选择。
4. 练习中按 J 选择「结束对局并回大厅」，再确认。多人对局正常结束后自动回大厅，房主也能提前结束全场。恢复期间请等待，之后即可选择新地图。

| 模式 | 玩法 |
| --- | --- |
| 大逃杀 | 空降搜集装备，跟随安全区移动。最后存活的队伍胜出。 |
| 死亡竞赛 | 个人混战，默认 8 分钟，先达 30 杀者胜。到时按个人击杀数决胜，最高分并列则平局。3 秒后自动重生，优先远离对手。 |
| 爆破 | 恰好两队。跟随箭头前往 A 或 B 点，进攻方持续潜行 3 秒激活，防守方在 35 秒内持续潜行 5 秒解除。单人练习可连续完成两步。 |

练习提供单人自由体验，没有电脑对手。多人死亡竞赛至少需要两名非旁观玩家。其他模式至少需要两支队伍。所有模式均为休闲对局。

## 好友联机

所有玩家使用相同版本与枪包。房主在 J 菜单选择「好友联机」，输入好友的 Java 游戏名，点击邀请，再点击开放房间。不要提前使用原版局域网菜单。局域网内使用房主的局域网地址，跨网时将穿透工具 TCP 目标设为 127.0.0.1:25566，再把分配的外部地址发给好友。语音按「查看端口」的 UDP 值单独映射。需要有效的多人联机账号。锁房会清空邀请并移出访客，退出存档才关闭房间。外部穿透工具也要关闭。

## 从安装包新装

已有独立版本及地图的玩家直接进入游戏。新安装需准备 Java 17、Minecraft Java 1.20.1、Forge 47.4.28 或 47.4.29、Python 3.10 及以上。使用独立游戏目录。安装程序从清单中的上游地址下载并校验模组及枪包。房主和服主同时下载上方地图 ZIP，保持压缩状态，放在解压后的安装目录旁。只加入他人房间的玩家仅需安装包。

完整地图来自 [Oldshoes 与 Broville 建造团队](https://oldshoes.ca/) 的 Broville v11.3。本项目已获作者授权随版本分发。地图及第三方建筑的权利归各自作者所有，项目代码许可不涵盖这些资产。

在解压目录运行对应的一行。请将路径替换为实际的独立游戏目录。

~~~powershell
# 房主或单人游玩
python scripts/install.py --side client --instance ".\BattleMC" --bundled-world
# 仅加入好友房间
python scripts/install.py --side client --instance ".\BattleMC"
# 独立服务端
python scripts/install.py --side server --instance ".\BattleMC-Server" --bundled-world
~~~

单人进入 **BattleMC 1.0.2-alpha2** 存档即可。也可将 `--bundled-world` 替换为 `--world-source "地图 ZIP 的路径"`。安装器不会覆盖已有存档。首次进入新安装的原图副本时会自动布置大厅。独立服请先阅读 Minecraft EULA，按服务端提示处理后运行 start.bat 或 run.sh。独立服开局需要管理员权限，默认仅监听本机。详见[开服说明](server/Broville-Forge-1.20.1/开服说明.md)。

## 从 1.0.2-alpha1 升级

停服并退出游戏，备份整个实例。将新安装包 `binaries` 下的模组替换到客户端与服务端的 `mods` 文件夹，只保留一个 `mcmap-terrain`。已有合并版的 139 张图可继续使用。早期版本请在新实例安装完整地图以保留旧存档。

## 地图区域

五张结构地图的平面范围均为 160 × 160 格，每张设 4 个出生点、A / B 两个爆破点和 144 个候选物资点。物资按概率生成。Broville 的 A–F 六座城市战区保留原有 384 × 384 格范围。仅在原图副本上安装，先备份自建内容。创建大厅及加载相应结构时会覆盖下列坐标范围内的方块和容器。

| 区域 | 尺寸 | 起点 | 终点 |
| --- | --- | --- | --- |
| 大厅 | 6 × 9 | 1214 68 804 | 1219 72 812 |
| 潮汐庭院 | 160 × 160 | 1408 64 800 | 1567 79 959 |
| 赤沙驿站 | 160 × 160 | 1536 64 640 | 1695 79 799 |
| 霓虹货港 | 160 × 160 | 1472 64 960 | 1631 79 1119 |
| 霜天巨树 | 160 × 160 | 1360 64 560 | 1519 279 719 |
| 冬日集市 | 160 × 160 | 1568 64 800 | 1727 191 959 |

## 圣诞地图来源

霜天巨树取自 Skyfrost Tree（skyfrost-tree--53072.zip），冬日集市取自 Winter Fair（winter-fair-christmas-server-spawn-and-snowy-village-53009.zip）。两张地图截取中央街区，保留建筑高度，替换了 1.20.1 缺少的方块，并移除了原图实体和方块实体数据。第三方建筑的权利归原作者所有。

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

仓库已经包含五张结构地图。重新生成时，在 Python 3.10 及以上环境安装 numpy 和 nbtlib，并将两份原始 ZIP 放在同一个目录。生成器仅读取其中的 Litematica 建筑数据。

~~~powershell
python -B scripts/build_courtyard.py
python -B scripts/build_beta_maps.py
python -B scripts/build_xmas.py ".\原图"
~~~

可用 `python -B scripts/package_world.py` 从本地服务端维护的 Broville 副本生成完整地图附件，需要 nbtlib。

每图沿 X 和 Z 各分十块。原有 format 1 采用 16 格高的原版结构，format 2 将一整列写入一个压缩 NBT，按 Y、Z、X 顺序保存方块调色板索引，含空气。两者都按变动分块恢复。圣诞图的物资点取自可通行地面，用于限制空投和最终安全区落点。

在仓库根目录构建模组和安装包。

~~~powershell
python -B scripts/build_datapacks.py
.\mods\mcmap-terrain\gradlew.bat -p mods/mcmap-terrain build
python -B scripts/package_release.py
~~~

Minecraft、Forge、Broville 和第三方模组由各上游项目提供，分别遵循各自的发行条款。 [Minecraft 使用指南](https://www.minecraft.net/en-us/usage-guidelines)
