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

## Windows 上构建签名 Release 包

请自行生成并妥善保管发行签名密钥。将签名配置放在仓库外或已忽略的本机目录，内容为 Java Properties 格式：

~~~properties
storeFile=D:/private-signing/wenxin-release.p12
storePassword=你自己的密钥库密码
keyAlias=你自己的签名别名
keyPassword=你自己的签名密码
~~~

`storeFile` 使用签名文件的实际路径，Windows 路径请使用正斜线。然后在公开仓库根目录运行：

~~~powershell
$env:KEYSTORE_PROPERTIES = 'D:\private-signing\keystore.properties'
./scripts/android-preflight.ps1 -Build -Release
~~~

生成文件位于 `wenxin-android/app/build/outputs/apk/release/`。没有提供签名配置时，Release 构建入口会停止，不会把未签名包当成可发布安装包。私钥和密码不能提交到 Git；后续覆盖更新应继续使用同一签名。

## 获取对应版本源码

~~~powershell
git clone --branch v0.3.45-preview.1 --recurse-submodules https://github.com/David1975d/wenxin-public.git wenxin
cd wenxin
~~~

GitHub 自动生成的 Source code ZIP 不包含子模块的具体文件。完整构建请使用上面的 Git 命令，或在已有检出目录运行 `git submodule update --init --recursive`。根目录 `.gitmodules` 与各子模块提交固定依赖版本；上游及依赖的许可证保留在各自目录中。

## 验证与测试

~~~powershell
./scripts/android-preflight.ps1 -Build -ReviewTests
python -m unittest discover -s tests -p "test_*.py"
~~~
