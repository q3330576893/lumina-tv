package com.lumina.tv.ui.theme

import androidx.compose.ui.unit.dp

/** 布局间距令牌；保留各使用处的原始 dp 值与语义。 */
internal object LuminaSpacing {
    /** 紧凑标题或图标说明间距；用于登录导航标签与进度时间标签 */
    val Caption = 3.dp

    /** 紧凑内容间距；用于菜单内边距、卡片间隔和说明段落 */
    val Compact = 10.dp

    /** 内容留白；用于媒体信息卡、列表行和面板内边距 */
    val Content = 14.dp

    /** 详情主内容两侧安全区输入；仍通过 TvSafeArea 计算 */
    val DetailPageInset = 48.dp

    /** 双栏图文间距；用于详情海报右侧及登录导航与主体之间 */
    val HeroColumn = 30.dp

    /** 首页内容顶部留白；同步用于滚动定位和网格顶部 */
    val HomeContentTop = 76.dp

    /** 首页媒体网格底部留白；仍叠加运行时 focus gutter */
    val HomeGridBottom = 160.dp

    /** 首页横向安全区的原始输入；用于离线提示和媒体库页 */
    val HomePageInset = 34.dp

    /** 首页列表尾部滚动留白；防止尾行被导航遮挡 */
    val HomeScrollBottom = 140.dp

    /** 行内小间距；用于图文、标签和紧凑列表行 */
    val Inline = 6.dp

    /** 紧凑行内间距；用于徽标边距、状态点与说明文字 */
    val InlineTight = 5.dp

    /** 大间距；用于分组、导航和面板内容 */
    val Lg = 16.dp

    /** 登录双栏布局间距；用于横向内边距和品牌介绍分组 */
    val LoginSection = 26.dp

    /** 中间距；用于卡片内边距、列表项间隔和按钮内容 */
    val Md = 12.dp

    /** 提示文本留白；用于播放器提示条垂直内边距和人物图文间隔 */
    val Notice = 7.dp

    /** 页面安全区输入及宽松边距；用于首页、详情与播放器说明 */
    val PageInset = 40.dp

    /** 面板内容间距；用于弹层内边距、登录表单和网格行间隔 */
    val Panel = 18.dp

    /** 宽松面板内边距；用于详情选择器、播放设置和登录卡片 */
    val PanelLarge = 22.dp

    /** 播放器右下角操作组避让底部控制条的间距 */
    val PlayerActionsBottom = 112.dp

    /** 播放器右侧和控制条水平内边距；配合 playerOverlayPadding */
    val PlayerEdge = 36.dp

    /** 播放器片头跳过提示的底部避让间距 */
    val PlayerIntroBottom = 120.dp

    /** 播放器底部提示留白；用于解码提示和下一集提示 */
    val PlayerNoticeBottom = 96.dp

    /** 播放器快速面板底部避让间距 */
    val PlayerQuickPanelBottom = 164.dp

    /** 播放器快进反馈及警告条的底部避让间距 */
    val PlayerSeekBottom = 132.dp

    /** 播放器音量面板底部避让间距 */
    val PlayerVolumeBottom = 156.dp

    /** 大区段间距；用于详情操作内容、区段底部和首页主图底边 */
    val Section = 28.dp

    /** 小间距；用于列表、按钮内容和图文分隔 */
    val Sm = 8.dp

    /** 加大间距；用于页面内边距、媒体库卡片间隔和面板留白 */
    val Xl = 20.dp

    /** 微小间距；用于菜单段落、提示正文和焦点留白 */
    val Xs = 4.dp

    /** 区段间距；用于详情分组、播放器顶部和弹窗外边距 */
    val Xxl = 24.dp

    /** 极小间距；用于标签上下留白、表单分组微间隙 */
    val Xxs = 2.dp

    /** 最大基础间距；用于网格安全区输入和播放器浮层边缘 */
    val Xxxl = 32.dp
}
