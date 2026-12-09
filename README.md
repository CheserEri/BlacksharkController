# 手柄鼠标 · BlacksharkController

把蓝牙手柄变成 Android 系统级的鼠标：摇杆控制屏幕光标，面键点击 / 滑动，肩键回桌面 / 返回。

基于无障碍服务实现，**无需 root**，可在任意 App 之上工作。

## 功能

| 手柄操作 | 屏幕行为 |
|---|---|
| 左摇杆 | 移动鼠标光标 |
| X | 左键单击（按住连续点击） |
| B | 长按（等同右键菜单） |
| Y | 向上滑动 |
| A | 向下滑动 |
| LB / L2 | 返回桌面 |
| LT / L1 | 返回上一级（模拟右边缘左滑手势） |
| X+Y、X+A、X+B、Y+A、Y+B、A+B | 启动绑定的应用（可自定义） |

- 光标灵敏度、滑动距离、长按连发间隔均可在应用内调节；
- 组合键需在 0.25 秒内同时按下两个面键；
- 面键为松手触发，按住超过 0.25 秒开始连发。

## 界面

配置界面参照 Apple《人机界面指南》（HIG）的 iOS 设置风格设计：

- **分组列表**：分为「状态」「光标与滑动」「组合键启动应用」「按键说明」四组，每组上方有分组标题，下方有说明文字；
- **浅色 / 深色模式**：跟随系统自动切换，使用 iOS 系统色（主色 systemBlue，开关打开时为 systemGreen，破坏性操作为 systemRed）；
- **字号层级**：大标题 34sp、正文 17sp、副标题 15sp、分组标题 13sp；
- **控件**：iOS 样式的开关（51×31dp）和滑块，每行至少 44dp 高，点按时有高亮反馈；
- **弹窗**：圆角卡片样式，按钮文字不大写，「移除」为红色；
- **启动图标**：蓝色渐变底 + 白色手柄的自适应图标，支持 Android 13+ 主题图标；
- **光标**：iPadOS 风格的半透明圆形指针；
- **无障碍**：所有控件都有读屏标签，分组标题标记为标题。

> 截图待补充：可在 `docs/screenshots/` 下放置 `light.png`、`dark.png`，并在此处引用。

## 环境要求

- Android 14（API 34）及以上：摇杆模拟量通过无障碍 `onMotionEvent` 获取，低版本只能使用按键；
- 需要开启「无障碍服务」，悬浮光标使用 `TYPE_ACCESSIBILITY_OVERLAY`，**不需要**悬浮窗权限；
- 已适配手柄：黑鲨双翼手柄 L（`黑鲨双翼手柄L-0878`），其它标准 HID 手柄同理可用。

## 安装与使用

1. 从 [Releases](https://github.com/CheserEri/BlacksharkController/releases) 下载 `BlacksharkController-*.apk`；
2. 安装后打开应用，进入「设置 → 无障碍 → 手柄鼠标」开启服务（部分机型需在应用详情中允许「受限制的设置」）；
3. 回到应用打开「鼠标模式」，之后可退出应用，手柄在任何界面都能控制屏幕；
4. 如需组合键启动应用，在「组合键启动应用」中为每组按键绑定一个 App。

> MIUI / 类 MIUI 系统在**覆盖安装后会自动关闭无障碍服务**，重新开启即可。

## 构建

需要 JDK 17、Android SDK（compileSdk 35）与 Gradle 8.14。

```bash
# 在项目根目录创建 local.properties
sdk.dir=/path/to/android-sdk

# 调试包
gradle assembleDebug

# 发布包（需签名配置，见下）
gradle assembleRelease
```

发布签名使用项目根目录的 `keystore.properties`（**不入库**）：

```properties
storeFile=keystore/release.jks
storePassword=******
keyAlias=blackshark
keyPassword=******
```

缺失该文件时 `assembleRelease` 会产出未签名包。

## 实现要点

- **全局输入**：`AccessibilityService` 开启 `flagRequestFilterKeyEvents` 接收按键，Android 14+ 通过 `setMotionEventSources(SOURCE_JOYSTICK | SOURCE_GAMEPAD | SOURCE_DPAD)` + `onMotionEvent` 获取摇杆模拟量，不抢占窗口焦点，因此切换应用不失效；
- **屏幕注入**：`dispatchGesture` 注入点击 / 长按 / 滑动，`performGlobalAction` 执行回桌面；返回优先注入右边缘左滑，失败时回退系统返回；
- **光标平滑**：`Choreographer` 按帧积分位移，55ms 指数平滑，与手柄上报频率解耦，避免单轴抖动；
- **手势队列**：上一个手势尚未结束时会排队（最多 2 个），避免快速连按被丢弃。

## 目录结构

```
app/src/main/java/com/blackshark/controller/
├── MainActivity.java              # 配置界面
├── CursorAccessibilityService.java# 手柄输入 + 光标 + 手势注入
├── GamepadMouseService.java       # 前台服务（常驻通知）
├── CursorView.java                # 光标绘制（iPadOS 风格指针）
├── Combos.java                    # 组合键定义
├── Prefs.java                     # 配置存储
└── Log.java                       # 限频调试日志
```

## 已知限制

- 无法在安全窗口（如密码输入、部分银行/游戏防作弊界面）注入手势；
- 部分 App 会自行处理返回手势，此时 LT 表现为系统返回；
- 组合键依赖面键的按键事件，不支持将摇杆方向作为组合键的一部分。
