# 顶栏胶囊（TopCapsule）

一个运行在 Android 8.0+（API 26）的顶部胶囊悬浮窗应用：在状态栏居中挖孔区域绘制胶囊，呈现通知、媒体播放、计时器、电池/耳机/手电筒状态、快捷操作面板与空闲时钟。基于 MIT 协议的开源项目 **SmartIsland** 改造，使用独立包名 `com.szy.topcapsule`、自有应用名与原创素材，由独立密钥签名。

> 当前版本：`1.0.0`（versionCode 1），targetSdk 32。

## 与原项目相比的改动

| 方面 | 处理方式 |
| --- | --- |
| 提权 | 移除 Shizuku 桥接与 `pm grant WRITE_SECURE_SETTINGS` 自我提权，不申请 `WRITE_SECURE_SETTINGS` |
| 无障碍守护 | 移除 `AccessibilityGuard` 与每 12 秒自动回写 `enabled_accessibility_services` 的 `KeepAliveService`；无障碍开关完全由用户在系统设置中控制 |
| 权限精简 | 仅保留 `VIBRATE`、`FLASHLIGHT`、`CAMERA`（仅手电筒）、`ACCESS_NOTIFICATION_POLICY`（勿扰）、`INTERNET`（歌词） |
| 机型硬编码 | 删除 `TALIH-BK1` 等机型判断，改为读取屏幕宽度/高度/dp/dpi 的通用 `DeviceProfile` |
| 字体 | 不含任何第三方商业字体，固定系统默认字重 |
| 品牌与素材 | 包名、应用名、图标、封面插画、演示文案、歌词全部重做 |
| 可读性 | 无障碍服务 `canRetrieveWindowContent="false"`，只识别前台应用包名用于过滤，不读屏不录音 |
| 文档 | 重写 |

## 功能

- **通知胶囊**：接收通知并展示标题/正文与最多 3 个操作按钮；支持按应用屏蔽通知。
- **媒体胶囊**：媒体会话（MediaSession）播放控制、进度与歌词（lrclib / 网易云接口，可关闭联网）。
- **快捷面板**：手电筒、勿扰、锁屏三列按钮，音量条，屏幕亮度/电池/耳机状态提示。
- **勿扰时段**：可设定起止时间（支持跨零点），时段内不弹出通知。
- **应用过滤**：可设「白名单（仅这些应用显示）」或「黑名单（这些应用不显示）」，跟随当前前台应用包名切换。
- **外观**：深色 / 浅色 / 毛玻璃 / 跟随封面；6 种主色调；空闲胶囊时钟（可选显示日期）。
- **位置与尺寸**：垂直偏移 −150~+200 dp、水平偏移 −240~+240 dp、宽度 40%~300%、背景不透明度 35%~100%、圆角 40%~160%、字号 85%~125%，均支持负偏移以适配无边框/曲面屏。
- **手势**：单击、双击、长按可分别设为默认、快捷面板、锁屏、无动作（双击默认锁屏）。
- **演示**：一键预览通知/音乐/快捷面板样式。

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `BIND_ACCESSIBILITY_SERVICE` | 绘制 `TYPE_ACCESSIBILITY_OVERLAY` 胶囊、读取 `TYPE_WINDOW_STATE_CHANGED` 的包名 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | 读取通知与媒体会话 |
| `ACCESS_NOTIFICATION_POLICY` | 快捷面板切换勿扰模式（需在设置页授权） |
| `CAMERA` / `FLASHLIGHT` | 仅 `setTorchMode` 控制手电筒，不打开相机取景 |
| `VIBRATE` | 手势与锁屏触感反馈 |
| `INTERNET` | 在线歌词；关闭「歌词」即不发请求 |

## 构建

无需 Gradle，`build.sh` 直接串联 `aapt2 → javac → d8 → zipalign → apksigner`：

```bash
# 环境：JDK 17（随项目放在 .tools/jdk-17.0.21.1+2）、Android SDK（platform android-37.0、build-tools 36.0.0）、Python 3
bash build.sh --clean --check
```

- 产物：`build/TopCapsule-1.0.0.apk`（完整重建后复制到 `release/TopCapsule-1.0.0.apk` 归档）（完整重建后复制到 `release/TopCapsule-1.0.0.apk` 归档）
- 首次构建会在 `build/keys/topcapsule.jks` 生成独立密钥库（密码默认 `topcapsule`，可用 `KEYSTORE_PASS` 覆盖）；请妥善保管，后续升级需使用同一密钥。
- `--check` 会打印 badging 权限清单与签名校验结果；不加 `--clean` 为增量（当前脚本增量模式仅提示）。
- 可通过 `JDK_HOME`、`ANDROID_SDK_ROOT` 覆盖工具路径。

## 毛玻璃视觉参考

毛玻璃不是简单叠透明，而是参照小米 HyperOS「超级岛」的公开设计规范来定约束：

| 超级岛规范（HyperOS 开发者文档） | 本应用对应 |
| --- | --- |
| 常见问答明确：摘要态点击展开的卡片，背景色只能是深色 | 毛玻璃展开态固定深色冷调底，不随浅色主题变亮 |
| 摘要态文本总字数 ≤ 4 个汉字、无滚动 | 胶囊内文案以 4~6 字为主，超长一律省略号截断，不滚动 |
| 图标方形建议 ≥ 88×88 px，B 区组件宽高比约 1.45:1 | 通知/媒体图标按 dp 取整并保留最小可读尺寸，展开卡片图文分区 |
| 展开态模板圆角约为尺寸的 1/4（24dp→6dp、48dp→12dp） | 展开圆角基值 30dp 并随「圆角缩放」联动，面板内按钮/封面同样按比例取圆角 |
| 支持自定义强调色，大小字颜色一致 | 主色调统一驱动强调色、进度与按钮高亮 |
| 摘要态以摄像头左右分 A/B 区 | 胶囊水平偏移可调，以挖孔中心为基准定位 |

在缺乏公开「模糊参数」规范的前提下，毛玻璃质感由本应用自行设计：冷蓝灰半透明纵向渐变（`#D92A3442 → #B8141A24`）+ 上半部斜向柔光（最高 25% 白，高度 ≤ 66dp）+ 1px 内圈渐变描边（60%→4% 白）+ 外发丝描边，文字改用高明度冷白（`#FDFDFF` / `#C6CBD6`）保证对比度。设置页预览与悬浮窗使用同一套配色。

## 条款

- 原项目：[Android-Smart-Island](https://github.com/shiroko-fo-CN/Android-Smart-Island)（SmartIsland contributors），MIT License。
- 本改造版同样以 MIT 协议发布，`LICENSE` 保留原作者版权声明并追加修改者版权行；应用内「使用 → 开源许可」亦附完整 MIT 文本。
- 本改造版：同样以 MIT 协议发布；不含原项目名称/图标/字体等标识性素材。
- 未上传任何统计数据，无第三方 SDK，无广告。
