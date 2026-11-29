# Changelog
所有显著的变更都会记录在这个文件中，遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/) 规范。
本项目的版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)（主版本.次版本.补丁版本，如 1.2.3）。

### 近期更新日志（1.21.11 / 26.1 - 26.3 分支）

#### 2026-11-29
- **恢复并适配 Minecraft `1.21.11` 独立构建**：补齐 `BlockAndTintGetter`、`IntBoundingBox`（`malilib 0.27.5`）、`MultiPlayerGameMode.interactAt/interact`、`ChunkPos.asLong`、`GuiTextFieldGeneric.setTextWrapper` 跨版本兼容，并新增 `PrinterMixinPlugin` 过滤仅适用于 `26.1+` 的 Mixin 防止启动异常。
- **修复自动寻路 / 验证器在 MaLiLib 0.29.6+ 下的 `NoSuchMethodError` 崩溃**：`AutoWalkScanner` 与 `OptimizedSchematicVerifier` 改用兼容反射调用 `LayerRange.getAxis()`，彻底解决 MaLiLib 不同小版本间返回值类型从 `malilib.util.position.Direction$Axis` 变为原版 `Direction$Axis` 导致的崩溃。
- **新增「特殊打印」分类页**：将流体、实体打印与特殊交互类开关从「打印」页拆分归类（配置键值完全向下兼容）。
- **新增无轨矿车垫轨放置（`printRaillessMinecart`）**：当原理图中有矿车但无铁轨时，自动在支撑方块就位后铺设临时普通铁轨 -> 放齐矿车 -> 自动挖除并回收铁轨。
- **新增轨道自动放置矿车（`printMinecart`）**：支持普通、漏斗、箱子、动力、TNT 矿车（创造模式额外支持命令方块矿车）。
- **新增自动放置展示框（`printItemFrame`）**：支持普通/荧光展示框贴面放置、自动填入框内物品，并自动旋转至目标角度（`0–7` 档）。
- **新增自动放置盔甲架（`printArmorStand`）**：支持按原理图 45° 朝向自动摆放（保留俯仰角、同扇区免转头、发包后立即还原服务端朝向以防止视角拉动），并自动穿戴四件套防具。
- **新增水/岩浆桶直接放置流体与安全封口检查（`printWater` / `printLava` / `printFluidSafeEnclosure`）**：支持水源、岩浆源及含水方块直接注水。
- **新增选区「容器获取」木棍模式（`containerScan`）**：支持 3D 浮窗、准星高亮与鼠标中键打开清单界面，兼容单人直读与多人 Servux / MiniHUD 实体数据同步。
- **修复大选区进服卡顿与 OOM 崩溃**：限制进度扫描仅处理玩家视距内已加载区块并加入进服稳定缓冲，同时适配 Minecraft `26.3`。

### v1.2.3-dev

#### 2026-2-26
- 增加对16朝向方块部分支持(旗帜, 头颅)
- 修复告示牌悬挂状态错误(按住shift放置情况)
- 针对南瓜西瓜种子(茎)不同情况做特定处理

#### 2026-2-08
- 远程容器交互修复
- 配置选项默认值调整

#### 2026-2-07(refactor/build.218)
- 修复近期调整导致快捷潜影盒失效问题
- 修复添加填充方向"无"导致的null空指针问题
- 分支: refactor(版本build.210即以上), 重构了任务调度, 将打印等模式进行抽象化统一调度（handler）

#### 2026-2-04
- 翻新设置文本内容
- 添加文言文和繁体中文支持(AI)

#### 2026-2-03
- openinv 部分mixin修复

#### 2026-2-02
- 移除单模下单独的“打印按钮”

#### 2026-2-03
- 挖掘进度阈值默认值调整为100%

#### 2026-2-01
- 修复前几个版本破坏类调整导致的一系列问题(完善破坏, 修复破冰, 修复挖掘黑白名单)
- 将每刻放置数调整为1(符合原先设定, 之前是工作间隔 >0 情况下, 都是以1运行)
- 将每刻破坏数调整为20

#### 2026-1-30
- 完善比较器方块状态不一致破坏逻辑 [issues#78](https://github.com/BiliXWhite/litematica-printer/issues/78#issuecomment-3815415357)
- 添加 InventoryUtils.showMessageWithCooldown 冷却避免刷屏
- 将破坏统一由 InteractionUtils 类进行管理

#### 2026-1-29
- 添加[issues#78](https://github.com/BiliXWhite/litematica-printer/issues/78)
- 跳过放置列表常驻
- 添加破坏检查方块硬度选项

#### 2026-1-25
- 构建脚本调整, 为 Minecraft 26.1 提前准备
- 将破坏成功冷却调整为1TICK冷却, 避免小白认为挖掘不流畅
- 每刻破坏数量默认值调整为15个
- 挖掘模式下, 调整创造模式下挖掘不检查方块硬度
- 修复打印(新增)与打印热键序列化键名重复
- 更改选项名称(配置键名没改)
- 修复生存模式下无法挖掘问题