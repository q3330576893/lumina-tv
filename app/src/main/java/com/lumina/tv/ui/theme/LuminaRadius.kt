package com.lumina.tv.ui.theme

import androidx.compose.ui.unit.dp

/** 圆角半径令牌；保留各使用处的原始 dp 值与语义。 */
internal object LuminaRadius {
    /** 6dp；海报占位、剧集标记、播放器提示及小操作按钮圆角；不与相邻半径档位合并 */
    val Badge = 6.dp

    /** 14dp；媒体信息卡及登录输入框圆角；不与相邻半径档位合并 */
    val Card = 14.dp

    /** 17dp；34dp 标签按钮与服务器头像的胶囊圆角；不与相邻半径档位合并 */
    val CompactCapsule = 17.dp

    /** 10dp；重试按钮、设置行、剧集卡及服务器胶囊圆角；不与相邻半径档位合并 */
    val Control = 10.dp

    /** 23dp；详情主操作及 46dp 图标按钮圆角；不与相邻半径档位合并 */
    val DetailAction = 23.dp

    /** 22dp；选择弹窗和关闭操作圆角；不与相邻半径档位合并 */
    val Dialog = 22.dp

    /** 胶囊圆角的完整基础档位；现值来源于 Radius.pill。本轮保持已有 CircleShape 与圆角调用，不将固定半径改成 Full。 */
    val Full = 999.dp

    /** 2dp；导航指示条及音量进度条圆角；不与相邻半径档位合并 */
    val Indicator = 2.dp

    /** 16dp；服务器菜单行及播放器提示面板的大圆角；不与相邻半径档位合并 */
    val Lg = 16.dp

    /** 25dp；50dp 高登录主按钮圆角；不与相邻半径档位合并 */
    val LoginAction = 25.dp

    /** 12dp；详情操作控件、媒体信息入口和菜单行的常用圆角；不与相邻半径档位合并 */
    val Md = 12.dp

    /** 24dp；首页导航项圆角，玻璃容器调用的同值参数仍保留；不与相邻半径档位合并 */
    val Navigation = 24.dp

    /** 26dp；详情主图容器与登录导航栏圆角；不与相邻半径档位合并 */
    val Panel = 26.dp

    /** 28dp；首页离线提示与登录主卡片圆角；不与相邻半径档位合并 */
    val PanelLarge = 28.dp

    /** 18dp；详情海报、登录导航项和播放器退出提示圆角；不与相邻半径档位合并 */
    val Poster = 18.dp

    /** 19dp；38dp 高扫码入口圆角；不与相邻半径档位合并 */
    val ScanAction = 19.dp

    /** 8dp；人物卡、导航提示与播放器菜单项圆角；不与相邻半径档位合并 */
    val Sm = 8.dp

    /** 15dp；顶部小操作胶囊、登录 Logo 及历史服务器项圆角；不与相邻半径档位合并 */
    val SmallCapsule = 15.dp

    /** 20dp；通用面板、40dp 控件及媒体库卡片圆角；不与相邻半径档位合并 */
    val Xl = 20.dp

    /** 4dp；规格徽章与剧集时长标签小圆角；不与相邻半径档位合并 */
    val Xs = 4.dp
}
