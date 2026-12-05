package com.lumina.tv.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/**
 * 字号与行高成对管理；保留迁移前的实际字号及显式行高。
 * 只替换 fontSize 的旧调用继续继承 LocalTextStyle 的行高，避免改变既有布局。
 * 新调用可使用完整样式；不要将实际为 12sp 的旧别名映射到 Caption。
 */
internal object LuminaType {
    /** 页面主标题档位及演职人员头像首字（28sp）。 */
    val Display = TextStyle(fontSize = 28.sp, lineHeight = 36.sp)

    /** 区块标题；首页行标题固定为 18sp / 24sp（M25）。 */
    val SectionTitle = TextStyle(fontSize = 18.sp, lineHeight = 24.sp)

    /** 弹层标题及设置分组标题档位（16sp）。 */
    val Title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)

    /** 正文、chip 及卡内标题档位（14sp；chip 保持 M16 层级）。 */
    val Body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)

    /** 次要信息、排序按钮及诊断说明（13sp）。 */
    val BodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

    /** 辅助标签；保留旧 sp9/sp10/sp11 别名实际的 12sp 下限。 */
    val Label = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)

    /** 卡内副标题专用（11sp）；唯一低于 M16 下限的例外，不替换实际为 12sp 的旧别名。 */
    val Caption = TextStyle(fontSize = 11.sp, lineHeight = 14.sp)

    /** 首页导航标签；保留既有 13.5sp，避免合并字号改变宽度。 */
    val NavLabel = TextStyle(fontSize = 13.5.sp, lineHeight = 18.sp)

    /** 首页影片元信息、播放器网速及较大的辅助文字（15sp）。 */
    val BodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp)

    /** 详情播放按钮、服务器标识及播放器内核切换提示（17sp）。 */
    val ActionTitle = TextStyle(fontSize = 17.sp, lineHeight = 24.sp)

    /** 首页媒体库分类名及较大的导航符号（20sp）。 */
    val Heading = TextStyle(fontSize = 20.sp, lineHeight = 28.sp)

    /** 媒体库、登录连接面板及播放器节目标题（22sp）。 */
    val PanelTitle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp)

    /** 登录页品牌首字标识；保留既有 23sp。 */
    val BrandMonogram = TextStyle(fontSize = 23.sp, lineHeight = 30.sp)

    /** 媒体库页面标题及播放器缺失剧照时的片名（24sp）。 */
    val PageTitle = TextStyle(fontSize = 24.sp, lineHeight = 32.sp)

    /** 详情页片名；基线实际为 32sp，不改为 Display 的 28sp。 */
    val DetailTitle = TextStyle(fontSize = 32.sp, lineHeight = 40.sp)

    /** 首页 Hero 片名；保留既有 40sp / 48sp 配对。 */
    val HeroTitle = TextStyle(fontSize = 40.sp, lineHeight = 48.sp)

    /** 登录页 Lumina 品牌大字；保留既有 44sp。 */
    val BrandDisplay = TextStyle(fontSize = 44.sp, lineHeight = 52.sp)

    /** 首页影片简介；保留既有 14sp / 21sp 配对。 */
    val Overview = TextStyle(fontSize = 14.sp, lineHeight = 21.sp)

    /** 详情页影片简介；保留既有 13sp / 21sp 配对。 */
    val OverviewSmall = TextStyle(fontSize = 13.sp, lineHeight = 21.sp)
}
