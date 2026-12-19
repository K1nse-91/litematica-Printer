# 工作灵动岛 1.1.0

本目录保存 26.1.2、26.2、26.3 三版本的补丁源码、着色器、皮肤和四语文案。根目录 Gradle 工程保留历史版本。1.1.0 使用 Python 和 JDK 25 在固定 V8 基包上编译并替换相关类与资源。未修改的类直接继承自基包。请勿把 v8-source 中的构建输入一起放进 mods。

## Windows 构建

1. 在本目录执行 `python -m pip install numpy pillow`，准备 JDK 25。脚本默认使用 `D:/jdk25/bin`。
2. 按本机环境核对 build.py 的 root、profileJar 和 verify.py 的 j。需要 Fabric Loom 缓存中的三个 minecraft-client.jar、Gradle 依赖、MaLiLib，以及 26.3 实例的 Jade 和 MaLiLib。profileJar 只用来确定 mods 目录。请自行准备相应依赖。
3. 将 dsh26.1.2-0.27.10+261206.jar、dsh26.2-0.28.8+261206.jar、dsh26.3-0.29.2+261206.jar 放入本目录。
4. 依次运行以下命令。prepare.py 核对基包 SHA256 并提取三版编译输入及默认配置比对样本。可选放入 ../litematica-printer-26.1-26.3-ZzYoK-Island-v16.jar 以追加上一版回归对比。

```powershell
$env:PYTHONUTF8 = "1"
python prepare.py
python build.py
python verify.py
D:/jdk25/bin/java.exe -ea PawTest.java
```

成品为 `build-1.1.0+261220/litematica-printer-26.1-26.3-ZzYoK-1.1.0+261220.jar`。打包时间可能影响归档哈希。PawTest 是探头姿势的独立条件测试，实际动画与光影兼容性需在游戏中确认。
