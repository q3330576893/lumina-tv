package com.lumina.tv.ui.theme

import androidx.compose.ui.graphics.Color

/** 按原始 ARGB 保留各界面颜色及其语义角色。 */
internal object LuminaColors {
    /** 登录已有固定紫色强调值，不替代全局动态 Accent */
    val AccentLogin = Color(0xFFB69CFF)

    /** 登录光标、焦点图标及表单焦点描边的明亮紫色 */
    val AccentLoginBright = Color(0xFFD6C4FF)

    /** 登录主按钮普通态渐变终点 */
    val AccentLoginButtonEnd = Color(0xFF5544D6)

    /** 登录主按钮普通态渐变起点 */
    val AccentLoginButtonStart = Color(0xFF7C6BFF)

    /** 详情静态海报底部的暖黑遮罩端点 */
    val BackgroundDetailBackdropBottom = Color(0xF20B0A09)

    /** 登录扫码、详情简介/预览弹窗的黑色遮罩 */
    val BackgroundDialogScrim = Color(0xB3000000)

    /** 首页媒体库卡片获得焦点时的遮罩 */
    val BackgroundLibraryFocusedScrim = Color(0x77000000)

    /** 登录页面底色及无海报背景渐变终点；启动页也使用此值 */
    val BackgroundLogin = Color(0xFF07060C)

    /** 登录海报墙纵向遮罩终点，承担文字可读性 */
    val BackgroundLoginBackdropScrimBottom = Color(0xF207060C)

    /** 登录海报墙横向遮罩终点，承担文字可读性 */
    val BackgroundLoginBackdropScrimEnd = Color(0xCC07060C)

    /** 登录海报墙横向遮罩起点，承担文字可读性 */
    val BackgroundLoginBackdropScrimStart = Color(0x9907060C)

    /** 登录海报墙纵向遮罩起点，承担文字可读性 */
    val BackgroundLoginBackdropScrimTop = Color(0xE607060C)

    /** 详情视频播放时的轻量黑色遮罩；在两个渐变中复用 */
    val BackgroundScrimLight = Color(0x33000000)

    /** 详情和首页海报遮罩、播放器提示及弹层的中等黑色遮罩 */
    val BackgroundScrimMedium = Color(0x99000000)

    /** 详情静态海报顶部和横向中部的黑色遮罩 */
    val BackgroundScrimSoft = Color(0x4D000000)

    /** 详情底部与左侧遮罩、播放器错误弹窗与提示的强黑色遮罩 */
    val BackgroundScrimStrong = Color(0xCC000000)

    /** 播放器选项、剧集弹层的轻量背景遮罩 */
    val BackgroundScrimSubtle = Color(0x66000000)

    /** 详情海报遮罩的透明端点，保留黑色 RGB 与 alpha=0 */
    val BackgroundScrimTransparent = Color(0x00000000)

    /** 登录卡片普通态描边 */
    val Border = Color(0x1FFFFFFF)

    /** 播放器季选择控件普通态描边 */
    val BorderControl = Color(0x22FFFFFF)

    /** 登录扫码对话框描边 */
    val BorderDialog = Color(0x33FFFFFF)

    /** 详情媒体卡片顶部细线 */
    val BorderEdgeHighlight = Color(0x0FFFFFFF)

    /** 首页媒体库卡片顶部细线 */
    val BorderEdgeHighlightStrong = Color(0x22FFFFFF)

    /** 登录输入框普通态描边 */
    val BorderField = Color(0x24FFFFFF)

    /** 登录卡片获得焦点时的紫色描边 */
    val BorderLoginCardFocused = Color(0x55B69CFF)

    /** 登录文件现有 GlassLine 私有常量，保留其精确 alpha */
    val BorderLoginGlass = Color(0x47FFFFFF)

    /** 详情媒体信息卡片的描边 */
    val BorderMediaCard = Color(0x29FFFFFF)

    /** 首页导航项获得焦点时的描边 */
    val BorderNavigationFocused = Color(0x66FFFFFF)

    /** 首页筛选按钮普通态描边；登录导航条描边 */
    val BorderSubtle = Color(0x26FFFFFF)

    /** 首页筛选菜单分隔线；首页底部导航分隔线 */
    val Divider = Color(0x26FFFFFF)

    /** 首页服务器菜单的分隔线 */
    val DividerMenu = Color(0x30FFFFFF)

    /** 首页退出服务器危险操作的焦点底色 */
    val StateDangerFocused = Color(0x33FF6B81)

    /** 首页危险操作文字与播放器错误信息 */
    val StateError = Color(0xFFFF8A9A)

    /** 登录输入框错误描边；保留原有 copy(alpha = 0.7f) */
    val StateFieldError = Color(0xFFFF6B6B)

    /** 登录局域网配对未就绪指示点 */
    val StateInactive = Color(0xFF6B7280)

    /** 登录主按钮焦点态渐变终点 */
    val StateLoginButtonFocusedEnd = Color(0xFF5F4BE0)

    /** 登录主按钮焦点态渐变起点 */
    val StateLoginButtonFocusedStart = Color(0xFF8E7DFF)

    /** 登录协议选择控件的选中底色 */
    val StateLoginSchemeSelected = Color(0xFF6C5CE7)

    /** 登录配对通知条的状态底色 */
    val StatePairNoticeBackground = Color(0x222BD9C0)

    /** 登录最近服务器徽标的焦点状态底色 */
    val StateServerBadgeFocused = Color(0x3335E0C0)

    /** 登录局域网配对就绪指示点 */
    val StateSuccess = Color(0xFF35E0C0)

    /** 播放器解码及播放警告文字 */
    val StateWarning = Color(0xFFFFD28A)

    /** 详情人物卡片的焦点背景 */
    val SurfaceCastFocused = Color(0x20FFFFFF)

    /** 详情信息入口、登录输入框与首页导航的强调填充 */
    val SurfaceControlBackgroundEmphasis = Color(0x1FFFFFFF)

    /** 登录最近连接项、首页菜单行的微弱底色 */
    val SurfaceControlBackgroundFaint = Color(0x0FFFFFFF)

    /** 播放器操作按钮、首页控件的中等强度底色 */
    val SurfaceControlBackgroundRaised = Color(0x22FFFFFF)

    /** 次要按钮、输入框、标签与图标底座的低强度填充 */
    val SurfaceControlBackgroundSubtle = Color(0x14FFFFFF)

    /** 播放器选项禁用态填充 */
    val SurfaceControlDisabled = Color(0x0AFFFFFF)

    /** 登录、详情、首页和播放器按钮的焦点底色 */
    val SurfaceControlFocused = Color(0x2EFFFFFF)

    /** 首页筛选项、排序项与服务器项的焦点填充 */
    val SurfaceControlFocusedMedium = Color(0x26FFFFFF)

    /** 登录导航/服务器项与首页按钮的柔和焦点背景 */
    val SurfaceControlFocusedSoft = Color(0x24FFFFFF)

    /** 详情、首页和播放器控件的较强焦点填充 */
    val SurfaceControlFocusedStrong = Color(0x33FFFFFF)

    /** 详情媒体信息控件的轻微焦点填充 */
    val SurfaceControlHighlightSubtle = Color(0x0AFFFFFF)

    /** 登录表单卡片的底色 */
    val SurfaceLoginCard = Color(0xE60C0E16)

    /** 登录扫码对话框的底色，区别于 E60C0E16 */
    val SurfaceLoginDialog = Color(0xF20C0E16)

    /** 登录文件现有 Glass 私有常量，区别于各面板底色 */
    val SurfaceLoginGlass = Color(0x8A10141D)

    /** 登录左侧悬浮导航条的底色 */
    val SurfaceLoginRail = Color(0x9910121A)

    /** 首页媒体库卡片的基础底色 */
    val SurfaceMediaCard = Color(0xFF141B2B)

    /** 首页底部导航浮动提示的底色 */
    val SurfaceNavigationTooltip = Color(0xE610141D)

    /** 播放器季集和快速面板的未选中控件填充 */
    val SurfacePlayerControl = Color(0x18FFFFFF)

    /** 播放器快速面板和选项的高亮焦点底色 */
    val SurfacePlayerControlFocused = Color(0x55FFFFFF)

    /** 播放器菜单行和通用选项获得焦点时的明亮填充 */
    val SurfacePlayerControlFocusedFill = Color(0xE6FFFFFF)

    /** 播放器小操作按钮的明亮焦点底色 */
    val SurfacePlayerFocusedFill = Color(0xFFE8ECF2)

    /** 播放器解码警告和消息提示的底色 */
    val SurfacePlayerNotice = Color(0xAA10141D)

    /** 播放器进度预览、状态反馈和下集提示的面板底色 */
    val SurfacePlayerOverlay = Color(0xE6070A12)

    /** 播放器音量/亮度反馈进度条的轨道 */
    val SurfacePlayerProgressTrack = Color(0x44FFFFFF)

    /** 播放器续播信息的底色 */
    val SurfacePlayerResume = Color(0xCC0B1018)

    /** 播放器拖动预览时间标签的底色 */
    val SurfacePlayerTimeLabel = Color(0xAA070A12)

    /** 详情次要操作、人物及海报占位、播放器次要按钮填充 */
    val SurfaceRaised = Color(0x1AFFFFFF)

    /** 详情季选择控件的焦点底色 */
    val SurfaceSeasonFocused = Color(0x2AFFFFFF)

    /** 详情已选季的蓝色底色 */
    val SurfaceSeasonSelected = Color(0x3D6EA8FF)

    /** 首页当前服务器徽标的强调底座 */
    val SurfaceServerBadge = Color(0x2E6EA8FF)

    /** 首页加载占位海报的底色 */
    val SurfaceSkeleton = Color(0xFF18202D)

    /** 播放器跳过片头/片尾提示的普通底色 */
    val SurfaceSkipPrompt = Color(0x99070A12)

    /** 播放器跳过提示的焦点底色 */
    val SurfaceSkipPromptFocused = Color(0xCC070A12)

    /** 媒体信息卡片与次要操作控件的低强度底色 */
    val SurfaceSubtle = Color(0x12FFFFFF)

    /** 详情媒体标签文字及信息图标的强调前景色 */
    val TextEmphasis = Color(0xD9FFFFFF)

    /** 登录表单错误提示文字，不与其他错误红色合并 */
    val TextLoginError = Color(0xFFFF929D)

    /** 登录标题与正文的主文字色 */
    val TextLoginPrimary = Color(0xFFF7F5FF)

    /** 登录表单、说明和辅助标签的次级文字 */
    val TextLoginSecondary = Color(0xFFB7B0C9)

    /** 详情媒体信息卡片数量文字 */
    val TextMuted = Color(0x73FFFFFF)

    /** 首页底部导航未选中图标 */
    val TextNavigationIcon = Color(0xFFD6DEEB)

    /** 首页离线缓存提示文字 */
    val TextOfflineNotice = Color(0xFF9AA4B2)

    /** 强调色按钮上的深色文字和图标 */
    val TextOnAccent = Color(0xFF06101F)

    /** 详情和首页简介文字 */
    val TextOverview = Color(0xFFC9D5E8)

    /** 播放器投屏状态图标前景 */
    val TextPlayerIconPrimary = Color(0xE6FFFFFF)

    /** 播放器明亮焦点按钮上的深色图标 */
    val TextPlayerOnFocused = Color(0xFF0B1018)

    /** 播放器选项菜单明亮焦点行上的深色文字 */
    val TextPlayerOptionFocused = Color(0xFF101722)

    /** 详情媒体信息标题和值的主文字色，区别于现有 TextMain */
    val TextPrimary = Color(0xEBFFFFFF)

    /** 首页媒体库数量及箭头的次级内容色，alpha 精确为 CC */
    val TextSecondary = Color(0xCCFFFFFF)

    /** 详情简介文字的黑色阴影 */
    val TextShadow = Color(0xD9000000)

    /** 详情技术信息行的标签文字 */
    val TextTertiary = Color(0x80FFFFFF)

    /** 详情标题文字的黑色阴影 */
    val TextTitleShadow = Color(0xE6000000)
}
