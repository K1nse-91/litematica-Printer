# NOTICE — 内置破基岩引擎来源与许可

本仓库 `src/main/java/me/aleksilassila/litematica/printer/bedrock/` 下的
破基岩引擎（task/、util/、mixin/、mixin_extension/ 子包及 BedrockEngine、
EngineConfig、Debug、I18n 等类）缝合自：

- 项目：bunnyi116/fabric-bedrock-miner（"Bedrock Miner"）
- 地址：https://github.com/bunnyi116/fabric-bedrock-miner
- 来源提交：859756102d428bef1f980607e5abac4d2c3a6c1b（2026-09-29，preprocess-mojang 分支）
- 原许可证：GNU GPL-3.0

依 GPL-3.0 第 13 条，上述 GPL-3.0 代码并入本项目后，整体组合作品按
本项目许可证 **AGPL-3.0** 继续发布。原代码的版权声明归原作者所有；
各缝合文件头部均保留了来源与改动说明。

缝合时的主要改动（引擎核心逻辑保持原样）：

1. 包名 `com.github.bunnyi116.bedrockminer` → `me.aleksilassila.litematica.printer.bedrock`，
   类 `BedrockMiner` → `BedrockEngine`（去除 ModInitializer/指令注册/开发包依赖）。
2. `config.Config`/`ConfigManager` → `EngineConfig` 适配层：
   名单走本模组「破基岩-方块名单」配置；并行数走「破基岩-并行任务数」；
   楼层黑名单与区域任务功能未搬运（恒空）；空手右键开关恒禁用。
3. 转头：删除引擎自带的 `ServerboundMovePlayerPacketMixin`（与打印机
   `MixinServerboundMovePlayerPacket` 同注入点双 `@ModifyVariable` 冲突），
   `TaskLookManager` 改走打印机的静默看向通道 `ActionManager.look`。
4. `MinecraftMixin` → `GameModeTickCounterMixin`（原 dev.Context 的 tick 计数
   并入 `BedrockEngine.contextTicks`）。
5. `InventoryUtils.swapSlots` 的 `handleContainerInput`/`ContainerInput`
   改写为本项目源码命名约定 `handleInventoryMouseClick`/`ClickType`
   （26.1.2+ 由 versions/mapping-1.21.11-26.1.2.txt 统一改名）。
6. 调试输出开关改读本模组「核心-调试输出」；翻译键保持 `bedrockminer.*`
   并入本模组语言文件。
