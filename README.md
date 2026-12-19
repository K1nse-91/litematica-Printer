<p align="center">
  <img src="docs/images/icon.png" width="84" height="84" alt="ZzYoK 超级打印机图标">
</p>

<h1 align="center">Litematica Printer - ZzYoK 超级打印机</h1>

<p align="center">
  <a href="https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.1.0%2B261220"><img src="docs/images/version.svg" alt="v1.1.0+261220"></a>
  <img src="docs/images/fabric.svg" alt="Minecraft Fabric 26.1.2 / 26.2 / 26.3">
</p>

<p align="center">
  作者 <strong>K1nse_</strong> · 三版本合一 · 简体中文 / 繁體中文 / 文言 / English<br>
  <a href="https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.1.0%2B261220"><strong>下载正式版</strong></a> ·
  <a href="#安装与快捷键">安装与快捷键</a> ·
  <a href="#玩偶互动指南">玩偶互动指南</a> ·
  <a href="hud-island/">源码与构建</a>
</p>

按 Litematica 投影自动放置方块，也能挖掘、挖沟、填充、排流体和破基岩。默认的**工作灵动岛**在屏幕顶部显示当前模式。按下 <kbd>Caps Lock</kbd> 开工，它会展开进度、速度、累计用时、预计剩余和物资信息。

## 实机展示

<table>
  <tr>
    <td width="55%" align="center"><img src="docs/images/obsidian-mining.png" alt="黑曜玻璃挖掘面板，圣诞帽玩偶手持钻石镐"></td>
    <td width="45%" align="center"><img src="docs/images/crystal-hearts.png" alt="冰晶玻璃与青蛙帽玩偶的摸头比心气泡"></td>
  </tr>
  <tr>
    <td align="center"><strong>黑曜液态玻璃</strong> · 挖掘时查看速度、用时和库存</td>
    <td align="center"><strong>冰晶液态玻璃</strong> · 左键摸头，收下一颗爱心</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/obsidian-water.png" alt="排流体模式下，圣诞帽玩偶拿起水桶"></td>
    <td align="center"><img src="docs/images/crystal-surprise.png" alt="冰晶玻璃上的青蛙帽玩偶举手受惊"></td>
  </tr>
  <tr>
    <td align="center">切换到排流体，玩偶也换上水桶</td>
    <td align="center">受到伤害时，玩偶会吓一跳</td>
  </tr>
</table>

## 安装与快捷键

1. 为 Minecraft **26.1.2、26.2 或 26.3** 安装 Fabric Loader，再安装对应游戏版本的 [Fabric API](https://modrinth.com/mod/fabric-api)、[MaLiLib](https://modrinth.com/mod/malilib) 和 [Litematica](https://modrinth.com/mod/litematica)。
2. 在[正式版发布页](https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.1.0%2B261220)下载 `litematica-printer-26.1-26.3-ZzYoK-1.1.0+261220.jar`。退出游戏，移走旧打印机包，将这一个 JAR 放入实例的 `mods/`，无需解压。
3. 进入世界，加载并定位投影，准备材料。按 <kbd>Z</kbd> + <kbd>Y</kbd> 选择工作模式，确认范围后开启工作。

| 默认按键 | 用途 |
| --- | --- |
| <kbd>Z</kbd> + <kbd>Y</kbd> | 打开打印机配置，查看模式、名单和热键 |
| <kbd>Caps Lock</kbd> | 切换工作总开关 |
| <kbd>F9</kbd> | 预览 HUD，选择「工作灵动岛」后切换材质、皮肤、头饰及休息提醒 |
| <kbd>左 Ctrl</kbd> + <kbd>G</kbd> | 关闭全部工作模式 |

已有配置会保留自定义按键。若仍显示旧浮窗，请按 F9 选择「工作灵动岛」。Minecraft 1.21.11 请使用[历史独立包](https://github.com/K1nse-91/litematica-Printer/releases/tag/v1.0.0%2B261213)。

## v1.1.0 更新与优化

### Apple Liquid Glass 风格的工作灵动岛

**黑曜**是默认材质，用烟熏深色衬托亮色文字。**冰晶**更通透，能看到背景在圆弧边缘产生的折射与棱镜微光。按 F9 点「材质」即可在两款之间切换，选择会自动保存。旧版「经典」和「自动昼夜」设置会回落到黑曜。

- 主岛、气泡、实时活动副岛和 F9 控制卡共用同一套材质。实时取景不可用时，自动切换为对应的玻璃贴图。
- 右侧副岛显示缺料、低血量、延迟和整理反馈。横向空间不足时，副岛会移到下方。
- 进度条上的光带随工作速度变化。展开与收起按每帧时间做亚像素插值。投影进度先统计已加载区块，走近新区块后再纳入计算。

### 3D 玩偶与 F9 控制面板

F9 悬浮卡片把样式、玩偶和提醒按钮集中在一起，底部为血条、经验条和快捷栏留出空间。双色按钮区分名称与当前选项，可切换 **K1nse_ 专属皮肤**和**当前玩家皮肤**。

玩偶会在岛顶散步，下雨撑伞，自动模式下夜间停工会躺上小床盖被休息。六种模式分别手持原版工作台、钻石镐、钻石铲、砖块、水桶和 TNT。

**10 款头饰**可选立体圣诞帽、猫耳、小皇冠、小嫩芽、折耳兔耳、天使光环、小恶魔角、青蛙大眼帽、大蝴蝶结和小巫师帽，也可以摘掉头饰。

### 玩偶互动指南

按 F9 或打开聊天栏，让鼠标指向玩偶。

| 操作 | 玩偶反应 |
| --- | --- |
| 左键点头顶、脸、身体或小脚 | 按命中部位原地回弹，摸头时比心 |
| 按住左键拖动 | 拎起时扑腾蹬腿，松开后弹落在新位置 |
| 右键轻戳 | 小跳转圈。3 秒内左右键合计点 5 次，触发晕乎乎彩蛋 |
| Shift + 左键 | 投喂曲奇、金苹果、甜莓或蛋糕 |
| 游戏中 1.5 秒内手动蹲起 3 次 | 触发同步蹲起摇，自动蹲走不计入 |

玩偶还会在进服时欢迎你，看到你进食会馋嘴，突然掉血会受惊，进度到 100% 时撒花庆祝。

### 计时、缺料和诊断

- **累计计时**从世界内开启工作总开关算起。暂停工作或退出世界会停表，重新开启、切换模式、换维度或重连后接着累计，重启客户端归零。每累计 10 分钟会收到彩色休息提醒，可在 F9 关闭。
- **缺料汇总**可在聊天栏或 F9 预览中点击缺料区域查看。数量按物品合并，列出整组和余数，只显示在本地聊天栏。
- **停工诊断**在任务未完成且连续 30 秒没有进展时，提示检查工具耐久、网络延迟、材料或目标。累计完成 1,000、5,000、10,000 个方块后会收到祝贺，之后每增加 10,000 个再提醒一次。

### 打印与渲染修复

- 调整多人服高延迟下的双箱摆放，修复朝向偏转 90° 或两个箱子未合并的问题。
- 关闭「自动放置水」后，打印机不会再向已放好的干燥可含水方块倒水，也不会因缺水反复拆放。
- 玩偶使用固定尺寸的帧缓冲，减少动画期间反复重建带来的卡顿。探头与互动时按左右手分别判断扒边姿势，修复重复手爪。睡眠时收好手脚，并调整被面、枕头和床脚位置。

## 更新与源码

默认开启 GitHub 正式版检查，来源为 `K1nse-91/litematica-Printer`。发现新版时会提示前往下载，**不会自动替换文件**。可在「常规 → 更新与诊断」关闭检查。

本版使用 [hud-island 中的补丁源码与构建脚本](hud-island/README.md)。根目录 Gradle 工程保留历史版本。请在服务器允许的范围内使用自动化功能。

## 作者与许可

由 **K1nse_** 维护，沿用 [Litematica Printer](https://github.com/aleksilassila/litematica-printer) 和 [BiliXWhite 二改版](https://github.com/BiliXWhite/litematica-printer) 的工作，保留原作者及上游贡献者署名。项目采用 [AGPL-3.0](LICENSE.md)，内置破基岩引擎的来源与许可见 [第三方声明](NOTICE-bedrock-engine.md)。
