package com.lumina.tv.ui.theme

import androidx.compose.ui.unit.dp

/** 组件宽高令牌；保留各使用处的原始 dp 值与语义。 */
internal object LuminaSize {
    /** 控件行高 46dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val ActionHeight = 46.dp

    /** 规格徽章默认容器高度 */
    val BadgeHeight = 20.dp

    /** 详情顶部规格徽章容器高度 */
    val BadgeHeightLarge = 22.dp

    /** 规格徽章默认图片高度 */
    val BadgeImageHeight = 12.dp

    /** 控件行高 40dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val ButtonHeight = 40.dp

    /** 组件宽度 96dp；用于现有 ButtonWidth 控件，不借用间距令牌 */
    val ButtonWidth = 96.dp

    /** 人物卡头像直径 */
    val CastAvatarSize = 96.dp

    /** 章节选择弹窗高度上限 */
    val ChapterDialogMaxHeight = 560.dp

    /** 控件行高 34dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val ChipHeight = 34.dp

    /** 控件行高 30dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val CompactActionHeight = 30.dp

    /** 控件行高 36dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val CompactButtonHeight = 36.dp

    /** 组件宽度 480dp；用于现有 CompactDialogWidth 控件，不借用间距令牌 */
    val CompactDialogWidth = 480.dp

    /** 控件行高 48dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val ControlRowHeight = 48.dp

    /** 详情源选择、收藏、已看和播放设置按钮的 46dp 正方形边长 */
    val DetailActionSize = 46.dp

    /** 组件宽度 164dp；用于现有 DiagnosticButtonWidth 控件，不借用间距令牌 */
    val DiagnosticButtonWidth = 164.dp

    /** 控件行高 42dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val DialogButtonHeight = 42.dp

    /** 组件宽度 560dp；用于现有 DialogMaxWidth 控件，不借用间距令牌 */
    val DialogMaxWidth = 560.dp

    /** 组件宽度 80dp；用于现有 DismissButtonWidth 控件，不借用间距令牌 */
    val DismissButtonWidth = 80.dp

    /** 剧集卡预览图片高度 */
    val EpisodeImageHeight = 112.dp

    /** 剧集卡预览图片宽度 */
    val EpisodeImageWidth = 200.dp

    /** 剧集快速面板宽度 */
    val EpisodePanelWidth = 420.dp

    /** 剧集卡观看进度条高度 */
    val EpisodeProgressHeight = 3.dp

    /** 对应关系未知时的播放器音轨标签宽度 */
    val FallbackTrackChipWidth = 210.dp

    /** 首页收藏行海报基准卡宽 */
    val FavoritePosterWidth = 130.dp

    /** 首页主图影片 Logo 预留高度 */
    val HeroLogoHeight = 96.dp

    /** 首页主图影片 Logo 预留宽度 */
    val HeroLogoWidth = 345.dp

    /** 首页主图单行元信息容器高度；不改字号 */
    val HeroMetadataHeight = 20.dp

    /** 首页主图两行简介容器高度；不改字号 */
    val HeroOverviewHeight = 42.dp

    /** 图标边长 22dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconAction = 22.dp

    /** 首页返回和工具按钮边长 */
    val IconButtonMd = 40.dp

    /** 播放器 OSD 图标按钮边长 */
    val IconButtonSm = 36.dp

    /** 图标边长 15dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconCompact = 15.dp

    /** 图标边长 18dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconIntermediate = 18.dp

    /** 图标边长 20dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconMd = 20.dp

    /** 图标边长 26dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconNavigation = 26.dp

    /** 图标边长 64dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconPlaybackOsd = 64.dp

    /** 图标边长 16dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconSm = 16.dp

    /** 图标边长 19dp；保持当前图标层级，不能改用相邻图标档位 */
    val IconToolbar = 19.dp

    /** 控件行高 52dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val LargeControlHeight = 52.dp

    /** 控件行高 56dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val LargeMenuRowHeight = 56.dp

    /** 媒体库网格卡片高度 */
    val LibraryCardHeight = 132.dp

    /** 媒体库网格卡宽；与 Adaptive 的最小列宽同步 */
    val LibraryCardWidth = 300.dp

    /** 媒体库标题与排序栏整体高度 */
    val LibraryHeaderHeight = 96.dp

    /** 媒体库横卡缩放前的图片基准高度 */
    val LibraryRowImageHeight = 150.dp

    /** 媒体库横卡缩放前的图片基准宽度 */
    val LibraryRowImageWidth = 280.dp

    /** 媒体库排序按钮宽度 */
    val LibrarySortButtonWidth = 112.dp

    /** 媒体库标题最大宽度 */
    val LibraryTitleMaxWidth = 260.dp

    /** 控件行高 50dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val LoginButtonHeight = 50.dp

    /** 登录错误文字预留行高；不改字号 */
    val LoginErrorHeight = 18.dp

    /** 登录导航 Logo 容器边长 */
    val LoginLogoSize = 46.dp

    /** 登录左侧导航项可聚焦区域边长 */
    val LoginRailItemSize = 58.dp

    /** 登录左侧导航栏宽度 */
    val LoginRailWidth = 78.dp

    /** 媒体信息图标底座边长 */
    val MediaInfoIconBox = 20.dp

    /** 媒体信息键值行高度 */
    val MediaInfoRowHeight = 26.dp

    /** 排序选中标记预留宽度 */
    val MenuCheckWidth = 22.dp

    /** 控件行高 38dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val MenuChipHeight = 38.dp

    /** 控件行高 44dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val MenuRowHeight = 44.dp

    /** 首页导航竖分隔线长度；粗细单独归 Stroke */
    val NavigationDividerHeight = 16.dp

    /** 控件行高 60dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val NavigationHeight = 60.dp

    /** 首页当前导航指示条高度 */
    val NavigationIndicatorHeight = 3.dp

    /** 首页当前导航指示条宽度 */
    val NavigationIndicatorWidth = 16.dp

    /** 首页每个导航项的容器宽度 */
    val NavigationItemWidth = 56.dp

    /** 人物卡整体宽度 */
    val PersonCardWidth = 112.dp

    /** 组件宽度 130dp；用于现有 PlayerConfirmationWidth 控件，不借用间距令牌 */
    val PlayerConfirmationWidth = 130.dp

    /** 组件宽度 520dp；用于现有 PlayerDialogWidth 控件，不借用间距令牌 */
    val PlayerDialogWidth = 520.dp

    /** 组件宽度 190dp；用于现有 PlayerFallbackButtonWidth 控件，不借用间距令牌 */
    val PlayerFallbackButtonWidth = 190.dp

    /** 播放器影片 Logo 预留高度 */
    val PlayerLogoHeight = 52.dp

    /** 播放器影片 Logo 最大宽度 */
    val PlayerLogoWidth = 320.dp

    /** 组件宽度 680dp；用于现有 PlayerMenuWidth 控件，不借用间距令牌 */
    val PlayerMenuWidth = 680.dp

    /** 组件宽度 64dp；用于现有 PlayerOptionMinWidth 控件，不借用间距令牌 */
    val PlayerOptionMinWidth = 64.dp

    /** 组件宽度 132dp；用于现有 PlayerRecoveryWidth 控件，不借用间距令牌 */
    val PlayerRecoveryWidth = 132.dp

    /** 播放设置选中页签指示条高度 */
    val PlayerTabIndicatorHeight = 2.dp

    /** 播放设置选中页签指示条宽度 */
    val PlayerTabIndicatorWidth = 28.dp

    /** 登录端口输入框宽度 */
    val PortFieldWidth = 92.dp

    /** 首页续播、默认海报行与骨架的基准卡宽 */
    val PosterRowWidth = 170.dp

    /** 详情推荐海报及骨架宽度 */
    val PosterWidth = 138.dp

    /** 二维码独立名义尺寸上限；保留 minOf 和剩余宽度计算 */
    val QrCodeMaxSize = 220.dp

    /** 快速面板列表高度上限；用于倍速及无季列表 */
    val QuickListMaxHeight = 250.dp

    /** 播放器快速面板最大高度 */
    val QuickPanelMaxHeight = 300.dp

    /** 组件宽度 100dp；用于现有 RetryButtonWidth 控件，不借用间距令牌 */
    val RetryButtonWidth = 100.dp

    /** 控件行高 32dp；用于现有按钮、标签或菜单行，宽度另行定义 */
    val RetryStripHeight = 32.dp

    /** 登录历史服务器标识圆形底座边长 */
    val SavedServerAvatarSize = 28.dp

    /** 登录历史服务器条目最大宽度 */
    val SavedServerMaxWidth = 380.dp

    /** 登录 HTTP/HTTPS 协议选项固定宽度 */
    val SchemeChipWidth = 74.dp

    /** 搜索结果卡片最小宽度（Adaptive 网格 minSize） */
    val SearchCardWidth = 150.dp

    /** 服务器头像圆形底座边长 */
    val ServerAvatarSize = 34.dp

    /** 首页服务器胶囊最大宽度 */
    val ServerCapsuleMaxWidth = 204.dp

    /** 首页服务器胶囊最小宽度 */
    val ServerCapsuleMinWidth = 92.dp

    /** 服务器胶囊箭头画布边长；路径坐标仍保留 */
    val ServerChevronSize = 8.dp

    /** 已存服务器列表滚动高度上限 */
    val ServerListMaxHeight = 260.dp

    /** 服务器切换下拉菜单宽度 */
    val ServerMenuWidth = 260.dp

    /** 媒体库排序下拉菜单宽度 */
    val SortMenuWidth = 180.dp

    /** 倍速快速面板宽度 */
    val SpeedPanelWidth = 260.dp

    /** 加载指示器直径 24dp；用于现有加载/请求状态 */
    val SpinnerLg = 24.dp

    /** 加载指示器直径 36dp；用于现有加载/请求状态 */
    val SpinnerLoading = 36.dp

    /** 加载指示器直径 20dp；用于现有加载/请求状态 */
    val SpinnerMd = 20.dp

    /** 加载指示器直径 16dp；用于现有加载/请求状态 */
    val SpinnerSm = 16.dp

    /** 登录配对状态点及功能标签点直径 */
    val StatusDotSize = 5.dp

    /** 字幕同步预设和增减按钮宽度 */
    val SubtitleTimingChipWidth = 90.dp

    /** 字幕、音轨和解码选项的标准标签宽度 */
    val TrackChipWidth = 148.dp

    /** 播放器拖动预览区域高度 */
    val TrickplayContainerHeight = 100.dp

    /** 播放器拖动预览图高度 */
    val TrickplayImageHeight = 90.dp

    /** 播放器拖动预览图宽度 */
    val TrickplayImageWidth = 160.dp

    /** 音量反馈进度条高度 */
    val VolumeTrackHeight = 4.dp

    /** 音量反馈进度条宽度 */
    val VolumeTrackWidth = 150.dp

    /** 组件宽度 120dp；用于现有 WideButtonWidth 控件，不借用间距令牌 */
    val WideButtonWidth = 120.dp
}
