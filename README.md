# 航图阅读器 (AeroChart Reader) — Android 版

桌面版 [AeroChartReader](https://github.com/)（WPF / .NET + WebView2）的 Android 移植版，用于在手机本机浏览航图 PDF 资料库。

## 功能（与桌面版一致）

- **航图根文件夹选择**：通过系统文件选择器（Storage Access Framework）选择手机本机文件夹，无需任何存储权限。
- **树形目录**：
  - 目录中含 `Charts.csv`（GBK 编码）时按终端航图解析：根据 `ChartName` / `PAGE_NUMBER` / `ChartTypeEx_CH` / `AptName_CH` 列把 `文件夹名-页码.pdf` 映射为航图名称，并按航图类型动态归类（"机场细则" 置顶），机场中文名追加到上级文件夹标题。
  - 否则按通用文档解析：`类别_编号.pdf` 按 `_` 前缀归类，编号层级（如 `1.2.3`）生成嵌套子文件夹。
- **ICAO 检索**：关键字过滤树（不区分大小写），命中项及其祖先链保留，无命中时弹窗提示；清空关键字还原整棵树。
- **PDF 阅读**：内嵌 pdf.js 渲染，默认按宽度适配（对应桌面版 `#view=FitH`），支持双指缩放、双击复位、滚动懒加载。
- **明亮 / 暗黑高对比度主题**：设置对话框内实时预览，与桌面版配色一致。
- **配置持久化**：`ChartReaderConfig.txt`（应用私有 filesDir，第 0 行文件夹 URI、第 1 行暗黑模式布尔值），与桌面版格式对应。

## 兼容性优先的设计

| 决策 | 原因 |
|---|---|
| `minSdk 21`（Android 5.0） | 覆盖最广的存量设备 |
| SAF 选择文件夹 | 全版本可用、无需运行时权限、不依赖厂商文件管理器 |
| pdf.js **1.10.100**（纯 JS，无原生库） | 不依赖 Google Play / 可更新 WebView；对老旧 WebView（Chromium 32+）兼容性最好 |
| 自定义 `appchart://` scheme + `shouldInterceptRequest` | 绕开 Android 10+ 禁止 `file://` 访问的限制，PDF 字节经缓存目录喂给 pdf.js |
| Java + AppCompat/RecyclerView | 无 Kotlin/Compose 版本门槛，旧设备运行稳 |
| 树目录递归遍历在后台线程 | 大目录不卡 UI |

## 构建

需要 JDK 17 与 Android SDK（platform 34、build-tools 34）：

```bash
./gradlew assembleDebug        # APK 输出: app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # 未签名的 release
```

> `gradle/wrapper/gradle-wrapper.properties` 中的 `distributionUrl` 使用腾讯云镜像（官方 services.gradle.org 在部分网络下不可达）；如需改回官方源，替换为 `https\://services.gradle.org/distributions/gradle-8.2-bin.zip` 即可。

## 使用

1. 打开应用 → 「⚙ 设置」→「浏览...」选择手机中的航图根文件夹（可进入子目录后选择）。
2. 左侧树中点开航图 PDF 即在读图区渲染。
3. 顶部「ICAO 检索」输入关键字（如机场 ICAO 代码）过滤目录。

> 提示：SAF 授权在应用重启后由 `takePersistableUriPermission` 保留；若系统回收授权，重新在设置中选择文件夹即可。