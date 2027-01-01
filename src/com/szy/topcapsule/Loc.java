package com.szy.topcapsule;

import android.content.Context;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 应用内文案本地化：以中文原文为键查英文译文。
 * 默认跟随系统语言（中文环境用中文，其余用英文），也可在设置页手动切换为简体中文 / English。
 */
public final class Loc {
    private static final Map<String, String> EN = new HashMap<>();
    private static void p(String zh, String en) { EN.put(zh, en); }
    static {
        p("顶栏胶囊", "TopCapsule");
        p("初始化失败：", "Failed to initialize:");
        p("检测中…", "Checking…");
        p("已开启", "On");
        p("去开启", "Turn on");
        p("已恢复绘制", "Overlay drawing restored");
        p("请重新开关一次无障碍服务", "Please toggle the accessibility service off and on");
        p("请先在「权限」中开启无障碍服务", "Enable the accessibility service under Permissions first");
        p("请手动进入 设置 → 无障碍", "Please open Settings → Accessibility manually");
        p("无法打开该设置页", "Unable to open that settings page");
        p("外观：%s", "Theme: %s");
        p("已切换语言", "Language changed");
        p("安全保护", "Safety");
        p("权限", "Permissions");
        p("外观", "Appearance");
        p("语言", "Language");
        p("手势与唤出", "Gestures & Triggers");
        p("显示范围 · 应用过滤", "Visibility · App Filter");
        p("通知过滤 · 免打扰", "Notifications · Do Not Disturb");
        p("音乐", "Music");
        p("功能", "Features");
        p("试一试", "Try It");
        p("诊断与反馈", "Diagnostics & Feedback");
        p("使用", "Usage");
        p("上次异常", "Last Crash");
        p("分应用外观", "Per-App Appearance");
        p("备份与恢复", "Backup & Restore");
        p("检测到胶囊在 10 分钟内连续崩溃 3 次，已自动暂停悬浮层绘制以防影响系统。你的系统设置与无障碍开关均未被改动。", "The capsule crashed 3 times within 10 minutes, so overlay drawing was paused automatically to protect the system. Your system settings and accessibility switch were not modified.");
        p("恢复正常绘制", "Resume drawing");
        p("重新挂载悬浮层（若仍异常会再次自动暂停）", "Re-attach the overlay (it will pause again if still unstable)");
        p("无障碍服务", "Accessibility service");
        p("绘制胶囊、识别前台应用（不读取屏幕内容）", "Draws the capsule and detects the foreground app (never reads screen content)");
        p("通知使用权", "Notification access");
        p("读取音乐会话与通知，音乐胶囊依赖它", "Reads media sessions and notifications; the music capsule depends on it");
        p("勿扰模式控制", "Do Not Disturb access");
        p("快捷面板中的免打扰开关", "Used by the DND toggle in the quick panel");
        p("修改系统设置", "Modify system settings");
        p("快捷面板亮度调节需要它（不会改动其他系统设置）", "Required by the brightness buttons in the quick panel (no other system settings are changed)");
        p("已授权", "Granted");
        p("未授权", "Not granted");
        p("去授权", "Grant");
        p("深色", "Dark");
        p("浅色", "Light");
        p("毛玻璃", "Frosted");
        p("跟随封面", "Album Art");
        p("液态玻璃", "Liquid Glass");
        p("蓝", "Blue");
        p("绿", "Green");
        p("橙", "Orange");
        p("粉", "Pink");
        p("紫", "Purple");
        p("青", "Cyan");
        p("主色调", "Accent color");
        p("空闲封面", "Idle cover art");
        p("空闲胶囊与快捷面板用插画铺底", "Use the illustration as the background for the idle capsule and quick panel");
        p("空闲显示时钟", "Show clock when idle");
        p("常驻胶囊上显示当前时间", "Show the current time on the persistent capsule");
        p("时钟显示日期", "Show date with clock");
        p("时间后追加日期与星期", "Append date and weekday after the time");
        p("日期格式", "Date format");
        p("时钟显示秒", "Show seconds");
        p("时间中显示秒数（每秒刷新）", "Include seconds in the time (refreshes every second)");
        p("12 小时制", "12-hour");
        p("关闭时使用 24 小时制", "Off uses 24-hour time");
        p("月/日 周X", "M/d Weekday");
        p("月日 周X", "Month d, Weekday");
        p("年-月-日", "yyyy-MM-dd");
        p("月/日（无星期）", "M/d (no weekday)");
        p("垂直位置", "Vertical position");
        p("水平位置", "Horizontal position");
        p("胶囊宽度", "Capsule width");
        p("背景不透明度", "Background opacity");
        p("圆角大小", "Corner radius");
        p("文字大小", "Text size");
        p("液态玻璃流光强度", "Liquid glass glow intensity");
        p("液态玻璃流光速度", "Liquid glass flow speed");
        p("仅对「液态玻璃」主题生效", "Only applies to the Liquid Glass theme");
        p("单击胶囊", "Tap capsule");
        p("双击胶囊", "Double-tap capsule");
        p("长按胶囊", "Long-press capsule");
        p("当前：%s", "Current: %s");
        p("默认（展开当前卡片/快捷面板）", "Default (expand current card / quick panel)");
        p("总是打开快捷面板", "Always open quick panel");
        p("锁屏", "Lock screen");
        p("无动作", "No action");
        p("快捷面板", "Quick panel");
        p("锁屏需要 Android 9 及以上，并依赖无障碍服务。空闲时直接拖动胶囊可调整位置；从状态栏其他位置下滑展开通知栏。", "Lock screen requires Android 9+ and the accessibility service. Drag the idle capsule directly to reposition it; swipe down elsewhere on the status bar to open the notification shade.");
        p("过滤模式", "Filter mode");
        p("关闭（所有应用都显示）", "Off (show in all apps)");
        p("仅白名单应用显示", "Show only in whitelisted apps");
        p("黑名单应用不显示", "Hide in blacklisted apps");
        p(" / 仅显示勾选应用", " / show checked apps only");
        p(" / 隐藏勾选应用", " / hide checked apps");
        p("清空当前列表", "Clear current list");
        p("移除这个模式下已勾选的全部应用", "Remove all apps checked in this mode");
        p("白名单模式：只有下面勾选的应用里才显示胶囊，其余应用全部隐藏。", "Whitelist: the capsule only appears in the apps checked below; all other apps hide it.");
        p("黑名单模式：下面勾选的应用里不显示胶囊，其余应用正常显示。", "Blacklist: the capsule is hidden in the apps checked below; all other apps show it normally.");
        p("共 %d 个可启动应用。修改后立即生效，无需重启无障碍服务。", "%d launchable apps. Changes take effect immediately; no need to restart the accessibility service.");
        p("选择「仅白名单应用显示」或「黑名单应用不显示」后，这里会列出可启动的应用供勾选。", "Choose \"Show only in whitelisted apps\" or \"Hide in blacklisted apps\" to list launchable apps here.");
        p("免打扰时段", "Do Not Disturb schedule");
        p("时段内普通通知不再弹出胶囊提醒", "Suppress capsule alerts for regular notifications during this window");
        p("开始时间", "Start time");
        p("每天从这个时间起静默", "Silence begins at this time every day");
        p("结束时间", "End time");
        p("到这个时间恢复正常提醒", "Alerts resume at this time");
        p("通知应用（关闭后不上岛）", "Notifying apps (off = no capsule)");
        p("还没有记录到弹出过通知的应用。收到通知后，这里会列出应用供你单独关闭。", "No notifying apps recorded yet. Once a notification arrives, its app will appear here so you can mute it individually.");
        p("当前播放", "Now playing");
        p("点击可刷新媒体会话", "Tap to refresh the media session");
        p("未检测到播放器", "No player detected");
        p("已刷新媒体会话", "Media session refreshed");
        p("演示模式播放中", "Playing in demo mode");
        p("未检测到播放器，可点此重试", "No player detected. Tap to retry");
        p("需开启通知使用权", "Notification access required");
        p("音乐胶囊", "Music capsule");
        p("封面、歌词、进度与播放控制", "Album art, lyrics, progress and playback controls");
        p("歌词", "Lyrics");
        p("封面右侧滚动显示，上下句模糊", "Scrolling lyrics next to the cover, adjacent lines blurred");
        p("在线歌词", "Online lyrics");
        p("LRCLIB 匹配 + 本地缓存，关闭后只用缓存", "LRCLIB lookup + local cache; off uses cache only");
        p("模拟播放（带封面与歌词）", "Demo playback (with art and lyrics)");
        p("无需播放器，立即查看完整音乐胶囊", "See the full music capsule instantly without a player");
        p("已推入演示音乐", "Demo track pushed");
        p("停止演示 / 关闭音乐胶囊", "Stop demo / hide music capsule");
        p("退出演示或隐藏当前音乐", "Exit demo or hide the current music");
        p("已关闭音乐胶囊", "Music capsule closed");
        p("充电动画", "Charging animation");
        p("插电自动弹开，没音乐时常驻显示电量", "Pops open when plugged in; shows battery when no music is playing");
        p("计时器", "Timer");
        p("快捷面板内置倒计时", "Countdown built into the quick panel");
        p("通知提醒", "Notification alerts");
        p("通知以胶囊形式弹出，显示真实应用图标", "Notifications pop up as a capsule with the real app icon");
        p("耳机连接提示", "Headset hint");
        p("插入耳机时轻提示", "Brief hint when a headset is plugged in");
        p("铃声与音量提示", "Ringer & volume hints");
        p("静音/振动/音量变化", "Silent / vibrate / volume changes");
        p("常驻显示", "Always visible");
        p("空闲也留一枚小胶囊，点一下展开快捷面板", "Keep a small capsule when idle; tap to open the quick panel");
        p("触感反馈", "Haptic feedback");
        p("点击与展开时轻微震动", "Subtle vibration on tap and expand");
        p("音乐卡片（封面 + 歌词 + 进度）", "Music card (art + lyrics + progress)");
        p("模拟一首歌，可拖动进度条", "Simulate a song with a draggable progress bar");
        p("电量环 + 快充识别", "Battery ring + fast-charge detection");
        p("推送一条通知", "Push a notification");
        p("应用图标 + 标题 + 正文 + 按钮", "App icon + title + body + button");
        p("启动 10 秒计时器", "Start a 10-second timer");
        p("可暂停、加时、取消", "Pause, add time, cancel");
        p("开关手电筒", "Toggle flashlight");
        p("导出诊断日志", "Export diagnostic log");
        p("设备信息 + 运行日志 + 上次异常；可复制或分享给我排查问题", "Device info + runtime logs + last crash; copy or share to help troubleshoot");
        p("清空日志与异常记录", "Clear logs and crash records");
        p("只清空本机记录，不影响任何设置", "Clears local records only; settings are untouched");
        p("已清空日志", "Logs cleared");
        p("诊断日志", "Diagnostic log");
        p("分享", "Share");
        p("复制", "Copy");
        p("关闭", "Close");
        p("展开背景", "Expanded background");
        p("仅影响展开后的卡片，收起态仍用主题胶囊底", "Applies to the expanded card; the collapsed pill follows the theme");
        p("跟随主题", "Follow theme");
        p("纯色", "Solid color");
        p("透明（无背景）", "Transparent (no background)");
        p("纯色背景颜色", "Solid background color");
        p("选择展开卡片的纯色底色", "Choose a solid color for the expanded card");
        p("纯黑", "Pure black");
        p("深空灰", "Space gray");
        p("石板蓝", "Slate blue");
        p("午夜紫", "Midnight purple");
        p("纯白", "Pure white");
        p("米白", "Warm white");
        p("浅灰", "Light gray");
        p("主题蓝", "Accent blue");
        p("已更新展开背景", "Expanded background updated");
        p("已更新纯色背景", "Solid background updated");
        p("允许拖动胶囊", "Allow dragging capsule");
        p("关闭后胶囊位置固定，只能在设置中调整", "When off, the capsule stays fixed; adjust its position in Settings");
        p("胶囊高度", "Capsule height");
        p("胶囊高度会等比缩放收起态的文字、图标与宽度；开启拖动时上下拖动可调整位置，横向滑动用于隐藏/唤出（卷轴式对称展开，重心固定）。液态玻璃两项仅对该主题生效。",
                "Capsule height proportionally scales the collapsed pill's text, icons and width. Drag vertically to reposition; swipe horizontally to hide/summon with a symmetric scroll reveal around a fixed center. Liquid glass sliders apply to that theme only.");
        p("横向滑动（对标小米卷轴动效）：从胶囊左右两侧向中间滑＝对称收起隐藏，从中间向左右两侧滑＝对称唤出 / 展开，重心始终固定、不随手指平移；关闭「允许拖动胶囊」后位置也不会移动。锁屏需要 Android 9 及以上；从状态栏其他位置下滑展开通知栏。",
                "Horizontal swipe (HyperOS scroll-style): swipe inward from either edge to roll the capsule shut symmetrically; swipe outward from the center to unroll or expand it. The center stays fixed and never follows your finger; turning off 'Allow dragging capsule' also locks its position. Lock screen requires Android 9+; swipe down elsewhere on the status bar to open notifications.");
        p("通知优先级", "Notification priority");
        p("名单内按名次优先显示，名单外按到达时间先后", "Listed apps show first in order; others follow arrival time");
        p("添加应用…", "Add app…");
        p("上移", "Move up");
        p("下移", "Move down");
        p("移出名单", "Remove from list");
        p("已在最前", "Already first");
        p("已在最后", "Already last");
        p("已在名单中", "Already in the list");
        p("已更新通知优先级", "Notification priority updated");
        p("通用降噪：常驻/前台服务/进度类通知不弹胶囊（Syncthing-Fork、Battery Monitor、F-Droid、番茄钟等）。默认已屏蔽 Syncthing-Fork、Kazumi、F-Droid、KomiStore、Tomato、Legado MD3、XNotes 的通知，可在上方单独恢复。",
                "General noise reduction: persistent, foreground-service and progress notifications never pop the capsule (Syncthing-Fork, Battery Monitor, F-Droid, Tomato, etc.). Notifications from Syncthing-Fork, Kazumi, F-Droid, KomiStore, Tomato, Legado MD3 and XNotes are muted by default and can be re-enabled above.");
        p("选择「仅白名单应用显示」或「黑名单应用不显示」后，这里会列出可启动的应用供勾选。默认已把 XNotes 手写笔记加入不显示名单，避免其顶部工具栏与胶囊重叠。",
                "Choose Whitelist or Blacklist to see installed apps here. XNotes is hidden by default so its top toolbar does not overlap the capsule.");
        p("无法调起分享，请改用复制", "Unable to share; please copy instead");
        p("已复制到剪贴板", "Copied to clipboard");
        p("复制失败", "Copy failed");
        p("顶栏胶囊诊断日志", "TopCapsule diagnostic log");
        p("分享诊断日志", "Share diagnostic log");
        p("单击药丸：按「手势与唤出」里的配置执行（默认展开当前卡片/快捷面板）\n双击药丸：默认锁屏，可在设置里改为快捷面板或无动作\n长按药丸：默认打开快捷面板（手电筒 / 勿扰 / 锁屏 / 计时）\n音乐卡：拖动进度条可跳转，点击左右键切歌，点左上角箭头收起", "Tap capsule: follows the Gestures & Triggers setting (default: expand current card / quick panel)\nDouble-tap capsule: lock screen by default; can be set to quick panel or no action\nLong-press capsule: opens the quick panel by default (flashlight / DND / lock / timer)\nMusic card: drag the progress bar to seek, tap prev/next to switch tracks, tap the top-left arrow to collapse");
        p("开源许可", "Open-source licenses");
        p("MIT License · 基于 SmartIsland 改造，保留原作者版权声明", "MIT License · Modified from SmartIsland, original copyright retained");
        p("清除记录", "Clear record");
        p("为单个应用覆盖主题与强调色；未设置时跟随全局", "Override the theme and accent for individual apps; unset apps follow the global settings");
        p("已为 %d 个应用设置独立外观", "%d apps have custom appearance");
        p("未设置任何应用", "No apps customized");
        p("选择应用", "Choose an app");
        p("外观主题：%s", "Theme: %s");
        p("强调色：%s", "Accent: %s");
        p("清除此应用的设置", "Clear settings for this app");
        p("跟随全局", "Follow global");
        p("已清除该应用的自定义外观", "Custom appearance cleared for this app");
        p("已设为独立外观", "Custom appearance saved");
        p("应用语言", "App language");
        p("跟随系统", "Follow system");
        p("简体中文", "简体中文");
        p("应用内界面语言；英文仅影响应用内文字，系统界面语言由系统设置决定", "In-app language; English only affects text inside the app");
        p("备份设置", "Back up settings");
        p("把当前全部设置导出为 JSON 文件（通过系统文件选择器保存）", "Export all current settings as a JSON file via the system file picker");
        p("恢复设置", "Restore settings");
        p("从 JSON 备份文件恢复（会覆盖当前全部设置）", "Restore from a JSON backup (overwrites all current settings)");
        p("已备份到所选文件", "Backup saved to the selected file");
        p("备份失败", "Backup failed");
        p("恢复成功，已应用备份中的设置", "Restored successfully; backup settings applied");
        p("恢复失败：不是有效的顶栏胶囊备份文件", "Restore failed: not a valid TopCapsule backup");
        p("确认恢复设置？", "Restore settings?");
        p("这会用备份文件覆盖当前全部设置（包括外观、过滤名单、手势、通知设置等），且无法撤销。", "This will overwrite all current settings with the backup (appearance, filter lists, gestures, notification settings, etc.) and cannot be undone.");
        p("恢复", "Restore");
        p("取消", "Cancel");
        p("快捷面板按钮", "Quick panel buttons");
        p("从下列动作中选择 1–3 个显示在快捷面板第一排", "Choose 1–3 actions for the first row of the quick panel");
        p("截屏", "Capture");
        p("亮度 +", "Bright +");
        p("亮度 −", "Bright −");
        p("手电筒", "Flashlight");
        p("关手电筒", "Torch off");
        p("勿扰", "DND");
        p("至少保留 1 个按钮", "Keep at least 1 button");
        p("最多选择 3 个按钮", "Choose up to 3 buttons");
        p("已更新快捷面板按钮", "Quick panel buttons updated");
        p("权限中的「修改系统设置」未开启，快捷亮度会先跳转到授权页", "Modify system settings is not granted; brightness buttons will open the permission page first");
        p("快捷操作", "Quick Actions");
        p("正在播放", "Now Playing");
        p("新通知", "New notification");
        p("快速充电", "Fast charging");
        p("正在充电", "Charging");
        p("静音", "Silent");
        p("振动", "Vibrate");
        p("响铃", "Ring");
        p("耳机已连接", "Headset connected");
        p("手电筒已开", "Flashlight on");
        p("手电筒已关", "Flashlight off");
        p("计时结束", "Timer done");
        p("继续", "Resume");
        p("暂停", "Pause");
        p("+1 分钟", "+1 min");
        p("通知", "Notification");
        p("打开", "Open");
        p("快速充电中", "Fast charging");
        p("静音模式", "Silent mode");
        p("振动模式", "Vibrate mode");
        p("响铃模式", "Ring mode");
        p("声音已切换到耳机", "Audio switched to headset");
        p("手电筒已开启", "Flashlight on");
        p("手电筒已关闭", "Flashlight off");
        p("开始计时", "Start timer");
        p("%d 分钟", "%d min");
        p("未知曲目", "Unknown track");
        p("暂无歌词", "No lyrics");
        p("夜航星", "Night Sky");
        p("星轨漫步（演示）", "Star Trail (Demo)");
        p("演示专辑", "Demo Album");
        p("示例提醒", "Sample Alert");
        p("这是一条用来预览通知胶囊样式的演示消息，不会出现在通知栏。", "A demo notification for previewing the capsule layout; it never appears in the notification shade.");
        p("示例应用", "Sample App");
        p("==== 顶栏胶囊（TopCapsule）诊断报告 ====\n", "==== TopCapsule Diagnostic Report ====\n");
        p("生成时间: ", "Generated: ");
        p("应用版本: ", "App version: ");
        p("机型: ", "Device: ");
        p("屏幕: ", "Screen: ");
        p("无障碍服务: ", "Accessibility service: ");
        p("通知使用权: ", "Notification access: ");
        p("已连接", "connected");
        p("未连接", "not connected");
        p("勿扰授权: ", "DND access: ");
        p("安全模式: ", "Safe mode: ");
        p("开启（已暂停绘制）", "on (drawing paused)");
        p("\n---- 关键设置 ----\n", "\n---- Key settings ----\n");
        p("主题: ", "Theme: ");
        p("偏移: x=", "Offset: x=");
        p("宽度缩放: ", "Width scale: ");
        p("背景不透明度: ", "Background opacity: ");
        p("圆角缩放: ", "Corner radius scale: ");
        p("字号缩放: ", "Font scale: ");
        p("空闲时钟: ", "Idle clock: ");
        p("开(含日期)", "on (with date)");
        p("开", "on");
        p("关", "off");
        p("空闲封面: ", "Idle cover: ");
        p("应用过滤: ", "App filter: ");
        p("白名单", "whitelist");
        p("黑名单", "blacklist");
        p("勿扰时段: ", "DND schedule: ");
        p("手势(单击/双击/长按): ", "Gestures (tap/double/long): ");
        p("\n---- 上次异常 ----\n", "\n---- Last crash ----\n");
        p("(无记录)\n", "(none)\n");
        p("\n…(已截断)", "\n…(truncated)");
        p("\n---- 运行日志（最近 ", "\n---- Runtime logs (last ");
        p(" 条） ----\n", ") ----\n");
        p("\n==== 报告结束 ====\n", "\n==== End of report ====\n");
        p("(暂无运行日志)\n", "(no runtime logs)\n");
        p("TopCapsule 诊断日志", "TopCapsule diagnostic log");
        p("语言: ", "Language: ");
        p("快捷按钮: ", "Quick buttons: ");
        p("分应用外观: ", "Per-app appearance: ");
        p("个应用", "apps");
        p("液态玻璃: 强度 ", "Liquid glass: intensity ");
        p("速度 ", "speed ");
        p("时钟格式: ", "Clock format: ");
        p("（含秒）", " (with seconds)");
        p("24 小时制", "24-hour");
        p("时间: ", "Time: ");
        p("知道了", "Got it");
        p("确定", "OK");
        p("已自定义", "Custom");
        p("已授权", "Granted");
        p("未授权", "Not granted");
        p("时间后追加月/日与星期", "Append date and weekday after the time");
        p("空闲时可直接拖动胶囊调整位置，上方数值会同步变化；「液态玻璃」的两项仅对该主题生效。", "Drag the idle capsule directly to reposition it; the values above update accordingly. The two Liquid Glass sliders only apply to that theme.");
        p("基于 MIT 协议的开源项目改造 · 独立签名与自有素材", "Modified from an MIT-licensed open-source project · Independently signed, original assets");
        p("歌词来自 LRCLIB / 网易云公开接口，仅发送歌名与歌手，不做任何数据上报", "Lyrics come from public LRCLIB / NetEase endpoints; only title and artist are sent, no data is uploaded");
        p("操作失败", "Operation failed");
        p("运行中 · 音乐与通知已接入", "Running · music and notifications connected");
        p("运行中 · 还需开启通知使用权", "Running · notification access still needed");
        p("未运行 · 请开启无障碍服务", "Not running · enable the accessibility service");
    }
    private Loc() {}

    private static volatile boolean cached = false;
    private static volatile boolean enCached = false;

    /** 语言设置变更后调用（SettingsStore 写入语言 / 恢复备份时） */
    public static void invalidate() { cached = false; }

    public static boolean isEn(Context c) {
        if (c == null) return false;
        if (cached) return enCached;
        int l = new SettingsStore(c).language();
        boolean en;
        if (l == SettingsStore.LANG_EN) en = true;
        else if (l == SettingsStore.LANG_ZH) en = false;
        else {
            String lang = Locale.getDefault().getLanguage();
            en = !(lang != null && lang.toLowerCase(Locale.ROOT).startsWith("zh"));
        }
        enCached = en;
        cached = true;
        return en;
    }

    public static Locale locale(Context c) {
        return isEn(c) ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE;
    }

    /** 英文模式下查表翻译；中文模式原样返回 */
    public static String t(Context c, String s) {
        if (s == null || s.isEmpty() || c == null) return s;
        if (!isEn(c)) return s;
        String e = EN.get(s);
        return e != null ? e : s;
    }

    /** 带占位符的翻译（%s / %d 等） */
    public static String fmt(Context c, String zh, Object... args) {
        String pat = t(c, zh);
        if (args == null || args.length == 0) return pat;
        try { return String.format(locale(c), pat, args); }
        catch (Throwable t) { return pat; }
    }
}