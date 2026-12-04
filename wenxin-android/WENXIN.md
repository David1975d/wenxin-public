# 构建问心

问心 Android 源码基于 [Trime](https://github.com/osfans/trime) 与 Rime。保留上游版权、GPL-3.0 许可证和各依赖的署名。构建会获取固定版本并校验哈希，原生引擎来源见 [PROVENANCE.json](app/prebuilt/PROVENANCE.json)。

## Windows 上构建 ARM64 调试包

准备 Git、Python 3.10 或以上、完整的 JDK 25，以及 Android SDK Platform 36 和 Build Tools 36.0.0。将环境变量 JAVA_HOME 和 ANDROID_HOME 分别指向 JDK 和 SDK。首次构建需要网络以获取固定的依赖。

在公开仓库根目录运行：

~~~powershell
git submodule update --init --recursive
./scripts/android-preflight.ps1 -Build
~~~

生成的 APK 位于 wenxin-android/app/build/outputs/apk/debug/。这条路径构建的是本地调试包。若需要从源码编译原生引擎，请参照 Trime 上游构建资料及本仓库的原生配置。

## 测试

~~~powershell
./scripts/android-preflight.ps1 -Build -ReviewTests
python -m unittest discover -s tests -p "test_*.py"
~~~
