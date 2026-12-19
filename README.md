# Litematica Printer - ZzYoK

为 [Litematica](https://modrinth.com/mod/litematica) 投影添加自动建造功能的 Minecraft Fabric 模组，基于 [BiliXWhite 二改版](https://github.com/BiliXWhite/litematica-printer) 修改，支持 **1.21.11、26.1.2、26.2、26.3**。26.x 提供三版本合一的 versionpack，1.21.11 使用独立版本。

> ZzYoK 版本由 **K1nse_** 维护。

前置模组：[Fabric API](https://modrinth.com/mod/fabric-api) · [MaLiLib](https://modrinth.com/mod/malilib) · [Litematica](https://modrinth.com/mod/litematica)

## 下载

**[工作灵动岛 V15 · 三版本通用包](https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.0.0+261217-island.15)** 支持 Minecraft 26.1.2、26.2 和 26.3。V15 修复了玩偶探头互动时多出一对手的问题。[查看灵动岛补丁源码与构建说明](hud-island/)。

Minecraft 1.21.11 和旧版单版本包见 [历史发布](https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.0.0+261213)。请移除旧包，每个实例只保留一个打印机 JAR。

## 功能概览

### 大图打印性能

- 原理图判定缓存与盒索引预计算，待办物品清单记忆化
- 空闲退避：无待办时自动降低扫描频率，有活立刻恢复
- 「工作时长预算」约束全部主流程，不卡主线程
- 「优先同种方块」定向扫描；缺料方块跳过继续打印，不全场停工
- 数据包模式失败重试表，重试不占放置额度
- 原理图移动/旋转/增删即时感知，打印无缝切到新位置

### 扫描白名单与自动寻路

- 扫描白名单：只有列表内的方块（∪ 验证器高亮的缺失方块）才会被打印与寻路
- BFS / DFS 双算法，先全局选「离玩家最近的原理图子区块」为中心
- DFS 按配置方向序深度探索 + 回溯；BFS 环形扩散搜索下一个中心
- 仅在渲染距离内（看得见地形）扫描与寻路
- 目标完成后锚定工作区块继续，不丢扫描进度
- 优先验证器缺失列表（离玩家最近）

### 放置与破坏

- 数据包打印 / 数据包挖掘，音效确认覆盖批量更新包
- 代替放置 + 代替列表：每行「代替1,代替2,...:目标」严格匹配注册路径/完整ID/精确译名，代替方块豁免「破坏错误方块」
- 破坏错误方块：破冰、放水（后置顺序，独立「优化放水逻辑」开关）
- 侦测器安全放置（等待服务器确认输入面）；漏斗/箱子朝向错误时破坏重放
- 协同挖掘（非阻塞式）、防流体挖掘、不破坏支撑方块
- 纱幕：列表内方块同 tick 发包秒破
- 修复旋转/镜像放置朝向；换挡类方块打印不再要求空手

### 水生植物清理与挖填

- 挖沟先清除海带、海草与 30 种活/失活珊瑚植物、扇及墙扇，再填实流体，最后挖空选区内部；外侧挡水墙保留。
- 填充模式同样先清再填。开启「选区接触方块计入范围」后，只扩展处理外侧植物及其清理后暴露的贴边水体。
- 清植物前检查填料，实心珊瑚块不属于植物清理目标。

### 补货与容器

- 快捷潜影盒模拟点击取货：隐藏容器会话、最大取货数量
- 快捷潜影盒自动补货：自主检测消耗（烟花火箭、不死图腾、箭矢等）
- 云仓库补货：「打印机补货」与「手动补货」分离，中键取货原理图方块优先
- Take It Out 远程取物默认关闭。启用后通过该模组的自动取物功能从世界容器补货。

### 投影渲染

- 「仅渲染方块」+「仅渲染方块列表」：列表外方块不渲染，缺失标记隐藏，多余/错误方块标记保留
- 配置变化自动重建原理图渲染
- HUD 显示交互范围内的模式进度与缺料。可在「渲染与校验」调整坐标、缩放，或按 F9 打开预览并拖动面板。工作 HUD 提供轻雾微透、极简轻纱、柔雾分层三种白雾样式，可在预览中实时切换。

### 自动寻路移动

- 「强制疾跑」为跑酷跳总开关：关闭时路径自动绕开缺口（含 1 格缺口）
- 平地长直线路段边跑边跳提速；路点飞越（含 45° 对角）正常推进
- 进入服务器自启动：进服自动开启打印机，死亡重生不重复触发

## 更新提醒

在「常规」启用检查更新，并将「更新来源仓库」设置为发布者的 GitHub `owner/repo`。检查默认关闭。

## 构建

```bash
git clone https://github.com/K1nse-91/litematica-Printer.git litematica-printer-ZzYoK
cd litematica-printer-ZzYoK
./gradlew build
```

| 产物 | 位置 |
|------|------|
| 多版本 jar（versionpack） | `./fabricWrapper/build/libs/` |
| 桌面通用包（构建 wrapper 后自动输出） | ~/Desktop/litematica-printer-26.1-26.3-ZzYoK.jar |
| 单版本 jar | `./fabricWrapper/build/tmp/submods/META-INF/jars` |

## License

本项目基于 [AGPL-3.0](LICENSE.md) 协议开源。
