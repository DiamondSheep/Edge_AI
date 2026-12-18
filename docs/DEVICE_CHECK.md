# 设备信息与运行环境检查

## 运行时信息来源

应用不在源码、资源或文档中写死具体设备参数。“信息”页展示的内容均在运行时从当前设备读取：

- 设备名称：依次读取系统提供的市场名称属性；若属性不可用，则回退为制造商与型号的组合。
- 型号、代号、制造商：读取 Build.MODEL、Build.DEVICE、Build.MANUFACTURER。
- SoC：优先读取 Build.SOC_MANUFACTURER 与 Build.SOC_MODEL，缺失时回退到 Build.HARDWARE。
- CPU 核心与指令集：读取 Runtime.availableProcessors() 与 Build.SUPPORTED_ABIS。
- 系统信息：读取 Build.VERSION.RELEASE、Build.VERSION.SDK_INT、Build.DISPLAY、Build.VERSION.SECURITY_PATCH 和系统内核版本。
- 屏幕、内存与存储：运行时通过 WindowManager、ActivityManager.MemoryInfo 和 StatFs 读取当前值。

因此，同一份 APK 在不同设备上会显示该设备自身的实际信息，不需要针对具体机型修改代码。

## 检查命令

检查开发环境和当前连接的设备：

~~~powershell
.\scripts\check-env.ps1
~~~

查看 ADB 设备列表：

~~~powershell
.\scripts\adb.ps1 devices -l
~~~

需要单独读取设备属性时，先从设备列表获取序列号，再执行：

~~~powershell
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.manufacturer
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.model
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.device
.\scripts\adb.ps1 -s <serial> shell getprop ro.soc.manufacturer
.\scripts\adb.ps1 -s <serial> shell getprop ro.soc.model
.\scripts\adb.ps1 -s <serial> shell getprop ro.build.version.release
.\scripts\adb.ps1 -s <serial> shell getprop ro.build.version.sdk
.\scripts\adb.ps1 -s <serial> shell getprop ro.product.cpu.abi
~~~

## 部署兼容性核对

- 指令集：GenieX AAR 内置 arm64-v8a 原生库，设备应支持 arm64-v8a。
- Android 版本：应用最低支持 Android 8.0（API 27）。
- 推理平台：应用推理固定使用 Hexagon NPU，设备需要具备 GenieX 支持的 NPU 运行时环境；以官方平台列表和实际运行结果为准。
- 存储空间：确认设备剩余空间足以容纳所选模型的 GGUF 与视觉投影文件，各规格大小见 README.md 和 docs/SETUP.md。
- 内存：应用加载前会按模型体积和当前可用内存做运行时预检；预检不足时会拒绝加载并保留模型缓存。

## 验证建议

1. 覆盖安装 APK 后启动应用，打开右上角版本徽标进入“信息”页。
2. 核对设备名称、型号、代号、制造商、SoC、系统版本、构建号、内核、分辨率、内存和存储是否与当前设备一致。
3. 返回主页，依次验证模型选择、下载或本地准备、加载、文字对话、图片输入、停止生成、卸载和重新加载。
4. 如需观察推理日志，使用 scripts/logcat.ps1 或应用内性能数据；具体吞吐、延迟和内存占用以当前设备实测为准。