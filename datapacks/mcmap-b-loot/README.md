# B 区物资指令测试

用于 **Minecraft Java 1.20.1 Forge + TaCZ 1.2.0-hotfix**，需要 `mcmap-terrain-0.2.15.jar`。把 `mcmap-b-loot.zip` 原样放进 `Broville-BR-Test` 存档的 `datapacks` 文件夹。`datapacks` 和 `level.dat` 在同一层。已有同名 ZIP 时用新版替换。升级 JAR 后重启游戏或服务器，用 `/datapack list enabled` 检查数据包是否启用。

## 登记和试跑

1. 站在希望刷出物资的位置，执行 `/function mcmap_b:point/add`。指令会用一个隐形 `marker` 记录你的脚底坐标，直接用地图里的地板即可。两个点至少相距约一格。先登记一个点试通，再布其他点。
2. 输入 `/function mcmap_b:round/start`，让所有已登记的坐标重新抽物资。每个点独立有 70% 概率刷出物资，单局数量会波动。指令会报告抽取点数和出货点数，并先清掉上一轮的展示和拾取区域。旧版已经登记过的点也能接着用。
3. 切到一个空的快捷栏格，右键拾取枪弹组合，枪进入主手，一整基础弹匣的备弹进入背包。M134 使用库存供弹，物资点单独刷枪。纯弹药用任意快捷栏格都能领取。背包装不下整批弹药时，物资留在原处。
4. 试着用同一个点领第二次，确认物资消失。重跑 `/function mcmap_b:round/start`，确认原点能刷新。
5. 输入 `/function mcmap_b:round/stop` 清理本局的展示和点击区域。要重新布点时，输入 `/function mcmap_b:point/clear_all` 清除登记和数据包添加的区块加载记录。

可以从别处用 `/execute positioned X Y Z run function mcmap_b:point/add` 登记指定位置，把 `X Y Z` 换成实际坐标。`Y` 填物资下方地面的表面高度。登记会保持点位所在的区块加载，使较远的点也能在开局或清理时找到。

需要重设 B 区边界时，站在 B 区内再执行 `/function mcmap_b:arena/b`，中心是 `X=-528, Z=2112`，边长为 `384`。

## 用物品快速布点

执行 `/function mcmap_b:point/tool` 取得「物资点布点器」。拿在主手，站到希望刷物资的位置，朝空处右键一下，会记录脚底坐标。透视开启时，新点会立即出现十字。拿到布点器的玩家通过领取指令获得编辑标记，指令权限由存档或服务器管理。

## 查看点位分布

- `/function mcmap_b:point/xray` 开启透视。所有已登记点上方有亮蓝十字，隔着墙也能看到。多人同场制作时，附近的其他玩家也能看到十字。 [Minecraft 的 `see_through` 显示属性](https://www.minecraft.net/en-us/article/minecraft-java-edition-1-19-4)
- `/function mcmap_b:point/xray_off` 关闭透视。`/function mcmap_b:round/start` 刷新物资时也会自动关闭。
- `/function mcmap_b:point/show` 和 `/function mcmap_b:point/hide` 控制个人粒子预览。该模式显示附近 128 格内的登记点，适合在开阔区域检查分布。

## 怎么改指令

在浏览器打开项目里的 `TaCZ-Loot-Editor.html`，勾选武器并调整档位。下载 `mcmap-weapon-pool.zip`，放进存档的 `datapacks`。运行 `/reload` 和 `/function mcmap_custom:apply` 后，用大厅的「加载地图」告示牌重新刷物资。应用会更新四档权重以及编辑器列出武器的档位和权重。

`.mcfunction` 是纯文本。游戏里输入 `/function mcmap_b:round/start` 时，会从上到下运行 `data/mcmap_b/functions/round/start.mcfunction`。文件里的每行指令省略开头的 `/`。后面做大厅按钮时，命令方块可以直接调用 `function mcmap_b:round/start`。

| 指令或文件 | 效果 |
| --- | --- |
| `/mcmap loot drop 70` | 设置单点出货概率，单位为百分比 |
| `/mcmap loot categories 20 55 7 5 3 10` | 设置枪械、子弹、配件、医疗、近战、投掷的地面权重 |
| `/mcmap loot tiers 10 20 30 40` | 设置 S、A、B、C 武器档位权重 |
| `/mcmap loot weight <物资ID> <权重>` 和 `/mcmap loot rank <武器ID> <s、a、b 或 c>` | 调整档内掉落并给单件武器改档 |
| `data/mcmap_b/functions/internal/spawn_point.mcfunction` | 控制物品在登记坐标上方的高度和姿态 |
| `data/mcmap_b/functions/internal/pickup.mcfunction` | 检查手上空位、发放物资和清掉展示 |

医疗及增益使用 CIB:R 的四种强心针。`item_display` 固定显示物品并提供视野剔除边界，战区模组收到 `interaction` 的右键事件后检查背包并发放物资。点位编辑预览在对局中暂停。枪型和弹药使用 TaCZ 1.20.1 的 `GunId` 和 `AmmoId`。 [Minecraft 展示与交互实体说明](https://www.minecraft.net/en-us/article/minecraft-java-edition-1-19-4) · [TaCZ 枪械数据](https://raw.githubusercontent.com/MCModderAnchor/TACZ/4a03859/src/main/java/com/tacz/guns/api/item/nbt/GunItemDataAccessor.java) · [TaCZ 弹药数据](https://raw.githubusercontent.com/MCModderAnchor/TACZ/4a03859/src/main/java/com/tacz/guns/api/item/nbt/AmmoItemDataAccessor.java)
