# M14 焦点路径测绘（修改前）

测绘时间：2026-11-29。以下行号均为修改前工作区，HEAD `3f27bdbf43c236a39bb050d9e65fe13208d0bb36`。

## 前置差异

- 工单基线是 `c10a4a7`；当前 HEAD 在其后增加 `056c740`（M13）和 `3f27bdb`（M13B）。`git merge-base --is-ancestor c10a4a7 HEAD` 返回 0。两次提交未修改本单涉及的 HomeScreen、HomeHeroCarousel、HomeHeroSelection、Components、SearchScreen、FavoritesScreen、DetailScreen、settings。保留当前基线，不回退、不修改播放器和数据/诊断目录。
- 工作区已有未跟踪 `app/src/androidTest/` 和四份 docs 文件，不属于本单。
- 当前媒体库分类为 `MediaLibrary` 的 `LazyVerticalGrid`（HomeScreen:1906），并无媒体库左侧 rail。设置页才有 `SettingsCategoryRail`。本单保持布局，M14-6 对应现有媒体库分类卡片/数据加载。

## 记法

U/D/L/R = up/down/left/right；E/X = enter/exit；“默认”表示未显式连接，由 Compose 空间搜索决定，不表示已经验证可达。除单列出的 E 外，各区域 X 均未显式设置。公共组件的内部 requester 也列出，避免把没有外部 requester 的可点击控件误记成不可聚焦。

## 首页、导航、媒体库

文件均为 `app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt`。

| 区域 | requester（声明/挂接行） | 显式方向 | 请求与竞争/断点 |
|---|---|---|---|
| 当前首页/收藏/媒体库 tab | `navFocus` 803 / 1643（仅 active tab） | D=`navContentFocus` 883 / 1644；左右默认 | Menu 918、服务器胶囊右键 1446、缩略图 U 都指向它；搜索/设置不是 active tab，未单独保留 requester，返回不能恢复到这两项 |
| 搜索、设置导航图标 | `FocusSurface.requestFocusRequester`（Components:358），未挂外部命名 requester；HomeScreen:1621-1622/1641 | D=`contentFocus`；其他默认 | 点击导航离开时没有保存具体图标焦点 |
| 服务器胶囊/菜单 | 无外部 requester，`capsuleInteraction` 1425；菜单项使用 FocusSurface 内部 requester | D=`contentFocus`（1440）；按键 R 请求 `navFocus` | `.focusProperties` 在 `.clickable` 后；D 直接请求画布，无未挂接恢复；菜单多数方向默认 |
| Hero 画布/缩略图组 | `heroArtworkFocus` 809，传作 `artworkFocus` 959；空画布 2271 / 行组 2289 | 空画布 U=`navFocus`；行组 E=`thumbnailFocus[currentIndex]` 2290；X 默认 | 初始/详情返回/Back 同一 effect 890-902 请求 artworkFocus；空行和行组互斥存在；这是组入口，不是首缩略图 |
| 第 i 张缩略图 | `thumbnailFocus` 2231 / 2305 | U=`navFocus` 2306；D 无 focusProperties，仅按键 2316 调 `onNavigateDown`；L/R 空间搜索，首尾消费按键 | `onFocusChanged` 2307 调 `selectThumbnail`，写父级 currentIndex；全体 item 在 2297 读 currentIndex。onFocus 请求与初始/归顶 effect、默认 BringIntoView 滚动交错 |
| 首页第一内容 | `firstContentFocus` 810；空态 980、继续观看 995、分类 1001、收藏 1005、海报行 1016 中只挂一处 | 空态 U=`heroArtworkFocus`；其余见下 | `navigateToFirstContent` 838-880：先直接 request；失败 scrollToItem 后重复 6 次并 delay(40)，最终 resetToHero；用 `.isSuccess` 把返回 false 也当成功；尚未挂接时可静默无焦点 |
| 继续观看 | 首卡用 `firstContentFocus`；每卡内部 `initialFocusRequester`（Components:443）；RowSection 2397/2457 | U=`heroArtworkFocus`（995），间接 E 当前缩略图；D/L/R 默认 | `restoreTargetId`/`focusedMediaSection` 决定卡片 `requestInitialFocus`，卡片延迟 120ms 请求；与 Hero 初始/返回 effect 没有单一所有者 |
| 首页媒体库分类行 | `firstItemFocus` 参数 1795 / 1822（可能为 firstContentFocus）；其他卡无外部 requester | 全方向默认 | FocusSurface 本地动画；没有与继续观看同列的 U 连接 |
| 收藏/分类海报行 | RowSection `firstItemFocus` 2409 / 2457；其余内部 initialFocusRequester | 未传 upFocus 时 U 默认；D/L/R 默认 | 无同列返回继续观看；`actualFocusItemId` 是无用参数，父级仍把变化值传入每行 |
| 媒体库分类网格 | `mediaLibraryContentFocus` 807 -> `firstItemFocus` 1877 / 1921；`restoreFocus` 1888 -> 上次 id 卡 | 所有方向默认 | `pendingRestoreId` 是一次恢复，但父级每次 focusedLibraryId 更新仍传入 MediaLibrary；1895 scrollToItem；1899 request，无失败回退 |
| 媒体库返回/排序 | `libraryBackFocus` 804 / 1039；`librarySortFocus` 805 / 1060 | 返回 R=排序；排序 L=返回；D 默认 | 排序关闭 scope delay(180) 清标记；FocusSurface 自行请求；排序菜单 effect delay(80) 后请求，可能与网格恢复竞争 |
| 排序菜单/升降序 | `sortItemRequesters` 265 / 1104；升降序无命名 requester | 菜单项方向默认 | LaunchedEffect(sortMenuOpen,librarySort) 312；被替换菜单项未挂接时无回退 |
| 媒体库影片网格 | 每卡内部 initialFocusRequester；requestInitialFocus 1194 | 第一行 U=`librarySortFocus` 1202；其余方向默认 | 内容读取在 LaunchedEffect 621，非焦点回调；loading 时显示 LoadingView 1162。恢复 requester 在滚动/数据未就绪时可能未挂接 |
| 电影/剧集通用网格 | 每卡内部 initialFocusRequester；遗留收藏首卡 `favoritesContentFocus` 806 / 1269 | 全方向默认 | 同上；并非侧栏分类实现 |
| 移除继续观看弹窗 | `removeFocus` 240 / 1352 | 默认 | LaunchedEffect(pendingResumeRemoval.id) 1334 帧后请求；弹窗具有单独焦点作用域 |

## 搜索页

文件 `SearchScreen.kt`。

| 区域 | requester / 行 | 方向及断点 | 请求竞争 |
|---|---|---|---|
| 输入框 | `inputFocus` 128 / 411 | 所有 focusProperties 未显式；空词 D 按键 413-416 -> pendingHistoryFocus 第一历史 | LaunchedEffect(Unit) 199 请求；历史恢复 effect 175 失败也请求输入框 |
| 清空、搜索、返回、筛选 chip、重试/加载更多 | FocusSurface 内部 requester；400/421/428/439/442/453/474/509/574/659 | U/D/L/R/E/X 均默认 | 没有 requestFocus=true，无主动请求 |
| 历史词 | `historyRequesters[entry]` 147-148 / 538 | 方向默认；删除后通过 pendingHistoryFocus -> 邻项/输入 | effect 175 帧等待、最多两次，searchGeneration 拒绝旧请求；删项同时存在初始输入请求的可能 |
| 历史删除按钮 | FocusSurface 内部 requester，542 | 方向默认 | 删除恢复使用词条 requester，按钮自身无命名 requester |
| 搜索结果网格 | PosterCard 内部 `initialFocusRequester`；493-497 | 方向默认 | `requestInitialFocus = item.id == focusedItemId`：每次焦点变化会重新驱动别的卡的 effect，并有 120ms 延迟，存在焦点竞争 |
| 最新推荐行 | PosterCard 内部 requester，564 | 方向默认 | 明确 requestInitialFocus=false，仅记录 focusedLatestId |

## 收藏页

文件 `FavoritesScreen.kt`（Home 收藏 tab 实际走此屏）。

- `firstItemFocus` 参数 35 / 挂接 146，对应 Home 的 `favoritesContentFocus` 806；每卡内部 requester 来自 Components:443。
- 网格各方向未显式设置，首行回导航依赖空间搜索。无 E/X。
- `restoreFocusId` 43 是一次恢复目标，加载/滚动恢复 77-85 后交给卡片 requestInitialFocus 140-147；focusedId 41 还用于背景，delay(160) 54 更新背景。不能把后者当成焦点节流修法。
- 卡片使用 PosterCard 的延迟请求。删除/重载若移除目标，需要 pager 的邻项 anchor 与网格挂接配合。

## 详情页

文件 `DetailScreen.kt`。

| 区域 | requester / 行 | 显式方向 | 请求与断点 |
|---|---|---|---|
| 简介 | `overviewFocus` 544 / 1217 | U=Cancel；D=`playFocus` 1219-1220 | overview 非空才存在；点击改变 overviewExpanded（animateContentSize 是展开内容，不是卡片焦点缩放） |
| 播放 | `playFocus` 543 / 1258 | 按钮组 U=overviewFocus 或 Cancel 1250；有进度时 R=playFromStartFocus 1255 | LaunchedEffect(item.id) 967 最多 3 帧请求，间隔 delay(120)；未按 active 限定 |
| 从头播放 | `playFromStartFocus` 547 / 1289 附近 | L=playFocus 1286；继承组 U | 只有有进度时挂接；R/D 默认 |
| 版本入口 | `sourceFocus` 548 / 1328 | 继承组 U；其余默认 | 关闭菜单 delay(120) 后请求 986-987，与详情初始请求可能竞争 |
| 收藏/已看、媒体信息、季/集、相似影片 | FocusSurface/PosterCard 内部 requester；演员/季项自有 focusable | 多数方向默认；媒体信息最后一项 R=Cancel 1642 | 影片/季集子项由当前内容生成，未提供跨区显式 requester |
| 版本弹窗 | `requesters` 1840、`entryFocuses` 1841 / 1863 | U/D=pickerNeighbor 或 Cancel；L/R=Cancel 1865-1868 | effect(initialKey) 1844 帧后请求第一项；弹窗独立焦点域 |

详情已有 `DetailNoBringIntoViewSpec` 214 / 1139：视口内距离 0；这不能替代首页自己的滚动边界。

## 设置页

`settings/SettingsScreen.kt`：`railRequester` 76 / 274；`contentFirstRequester` 77；已挂接行注册表 `focusRequesters` 80；`focusedRowKeys` 79；每分类 `listStates` 81。

- 分类：每项本地 focused（271）；只有当前 selected 挂 `railRequester`、R=contentFirstRequester（274-275）。上下/左/enter/exit 默认。焦点移动本身不选中，点击 282 才切换。`SettingsNavigation.SideRail` 是另一未在当前 SettingsScreen 使用的组件，不能误当作媒体库 rail。
- 首次 effect(Unit) 94 等待 120ms 请求 rail；分类 effect 223 等待 Motion.CATEGORY 后可能请求上次内容或 rail。focusEpoch 能拒绝过时恢复，但初始与分类 effect 有两条请求路径。
- 所有设置行通过 `SettingsRows.kt:424-427` 接收 requester；`SettingsFocusRow` 在 444-448 登记/注销，455 挂接，456-459 设置 L=rail、U/D=传入相邻行。R/E/X 默认。各行焦点为本地状态（434/461），不是 rail 父索引。

| 分类 | requester 声明 | 连接及断点 |
|---|---|---|
| 账户 SettingsAccount | `requesterCache` 60，`requesters[rowKeys]` 63；首项复用 contentFirstRequester | `accountFocusTargets(savedServerUrls)` 58 生成 current-edit、switch/edit/delete 各服务器、save-current、logout 的 U/D；L=rail。删除 effect 78 请求邻居、83 回退首项，可能与分类恢复重叠 |
| 外观 SettingsAppearance | `requesters[spec.key]` 63；baseTheme 为首项 | 首项 D=themeColor 104，首尾自指边界；中间大部分 U/D 默认（88-89） |
| 播放 SettingsPlayback | `requesters[rowKeys]` 104 | 10 行 U/D 显式相邻，首尾自指；L=rail |
| 字幕 SettingsSubtitles | `requesters[rowKeys]` 41 | 6 行 U/D 显式相邻，首尾自指；L=rail |
| 兼容 SettingsBackend | `requesters[rowKeys]` 90；`disclosureRequester` 132 | disclosure L=rail/U=bootLaunch 134-135；折叠子项 canFocus=false 163；收起时 disclosure 请求 140；隐藏项的连接需防止指向不可聚焦项 |
| 关于 SettingsAbout | `requesters[rowKeys]` 91 | 5 行 U/D 相邻（144-188）；L=rail；对话框控件独立默认导航 |
| 首页 SettingsHome | `requesters[view.id]` 77、show-all 79、hide-all 80 | 条目 L=rail，U/D 默认；views 为空时 show-all 复用首项 requester，避免无挂接首项 |

## ② 真正控制 Hero 可见区的状态与修法依据

1. HomeScreen:945 的 `heroHeight = minOf(maxHeight * 0.86f, maxHeight - 80.dp).coerceAtLeast(400.dp)` 只依赖屏幕尺寸。Hero:2244 直接使用它，未读 currentIndex。HeroDescription:2336-2366 的标题/元数据/简介区域高度固定（96/20/42dp），没有 expanded/descriptionVisible 状态。
2. 真正改变可见区域的是 `recListState`（HomeScreen:268），即外层 LazyColumn（946-950）的 firstVisibleItemIndex/firstVisibleItemScrollOffset。`heroIsAtTop` 296 也以此判断。Hero 是该列表第 0 项，并不是固定背景。
3. `ensureHeroAtTop` 297-307 总调用 scrollToItem(0)；Hero 获焦回调 963-967 再发起它；同时首页没有 LocalBringIntoViewSpec/边界配置，焦点可触发 LazyColumn 默认自动滚动。初次归顶与自动滚动存在两个所有者；在同一 focusGroup 内左右移动时 heroHasFocus 不变，归顶回调不会重新保护完整 Hero。graphicsLayer 改变卡片的变换矩形又会参与可见区请求。
4. `rowHasFocus` 2232 只控制横向 rowState 的自动轮播定位（2234-2240），不会改变 heroHeight；不是②的修复点。currentIndex 只用于选片、Crossfade 和卡片选中样式。
5. 修复必须由 Hero 整个 focusGroup 的 hasFocus 定义全览；视口内焦点移动的滚动距离应为 0；离开视口时瞬间 scrollToItem；Hero 归顶只能在进入 Hero 时一次执行。保持 0.86 和所有视觉常量。
6. 自动化将验证滚动/选择策略与接线；未连接真机，不能把静态定位宣称为已完成人工复现验收。

## M14 实施边界

- 先产出本文件，再编辑源代码。首页初始、返回恢复、方向导航统一串行处理，目标未挂接只重试一帧一次，然后选下一个合法目标/导航并记录日志。
- 焦点记忆不作为每张卡的视觉参数；本地焦点事件只更新自己的动画。明确的左右导航可选择 Hero 并暂停 30 秒；100 次纯焦点通知不得额外选片或滚动。
- 发现第二处 6 条截断：HomeHeroSelection:49 的 pick(..., 6)。COUNT 与此调用必须同步，否则只修改 HomeHeroCarousel.COUNT 仍到不了 24 张。

## 修改前逐行索引

下方由 rg 从上述文件及公共组件生成，包含全部 requester、focusProperties、方向、请求调用，供核对表中默认连接与条件挂接。
```text
app/src/main/java/com/lumina/tv/ui/components/Components.kt:49:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/components/Components.kt:51:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/components/Components.kt:52:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/components/Components.kt:340:    focusRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/components/Components.kt:358:    val requestFocusRequester = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/components/Components.kt:361:            runCatching { requestFocusRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/components/Components.kt:372:            .then(if (requestFocus) Modifier.focusRequester(requestFocusRequester) else Modifier)
app/src/main/java/com/lumina/tv/ui/components/Components.kt:373:            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
app/src/main/java/com/lumina/tv/ui/components/Components.kt:374:            .focusProperties { canFocus = enabled }
app/src/main/java/com/lumina/tv/ui/components/Components.kt:401:internal fun ResumeRemovalPill(focusRequester: FocusRequester, onClick: () -> Unit) {
app/src/main/java/com/lumina/tv/ui/components/Components.kt:407:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/components/Components.kt:436:    focusRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/components/Components.kt:437:    upFocus: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/components/Components.kt:443:    val initialFocusRequester = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/components/Components.kt:462:            runCatching { initialFocusRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/components/Components.kt:470:            .focusRequester(initialFocusRequester)
app/src/main/java/com/lumina/tv/ui/components/Components.kt:471:            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
app/src/main/java/com/lumina/tv/ui/components/Components.kt:472:            .focusProperties { if (upFocus != null) up = upFocus }
app/src/main/java/com/lumina/tv/ui/screens/FavoritesScreen.kt:10:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/FavoritesScreen.kt:35:    firstItemFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/FavoritesScreen.kt:146:                            focusRequester = if (index == 0) firstItemFocus else null,
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:81:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:83:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:84:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:543:    val playFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:544:    val overviewFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:547:    val playFromStartFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:548:    val sourceFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:973:            catchingRequest { playFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:987:            catchingRequest { sourceFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1217:                                    .focusRequester(overviewFocus)
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1218:                                    .focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1219:                                        up = FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1220:                                        down = playFocus
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1249:                            Modifier.focusGroup().focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1250:                                up = if (it0.overview != null) overviewFocus else FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1254:                                modifier = Modifier.height(52.dp).width(128.dp).focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1255:                                    if (it0.positionTicks > 0L) right = playFromStartFocus
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1258:                                focusRequester = playFocus,
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1285:                                    modifier = Modifier.height(52.dp).width(108.dp).focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1286:                                        left = playFocus
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1289:                                    focusRequester = playFromStartFocus,
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1328:                                    focusRequester = sourceFocus,
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1642:                                    if (index == 3) Modifier.focusProperties { right = androidx.compose.ui.focus.FocusRequester.Cancel }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1840:    val requesters = remember { mutableMapOf<String, FocusRequester>() }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1841:    val entryFocuses = entries.map { (id, _) -> requesters.getOrPut(id) { FocusRequester() } }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1846:            initialKey?.let { catchingRequest { requesters.getValue(it).requestFocus() } }
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1863:                                    .focusRequester(entryFocuses[index])
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1864:                                    .focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1865:                                        up = pickerNeighbor(index, -1, entries.size)?.let(entryFocuses::get) ?: FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1866:                                        down = pickerNeighbor(index, 1, entries.size)?.let(entryFocuses::get) ?: FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1867:                                        left = FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1868:                                        right = FocusRequester.Cancel
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1961:        enter = expandVertically(tween(180)) + fadeIn(tween(180)),
app/src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt:1962:        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:22:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:23:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:24:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:240:    val removeFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:265:    val sortItemRequesters = remember { SORT_LABELS.keys.associateWith { FocusRequester() } }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:315:            runCatching { sortItemRequesters[librarySort]?.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:803:    val navFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:804:    val libraryBackFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:805:    val librarySortFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:806:    val favoritesContentFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:807:    val mediaLibraryContentFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:809:    val heroArtworkFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:810:    val firstContentFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:851:        if (runCatching { targetFocus.requestFocus() }.isSuccess) return true
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:860:                            if (runCatching { firstContentFocus.requestFocus() }.isSuccess) return@launch
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:870:                    runCatching { favoritesContentFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:876:                    runCatching { mediaLibraryContentFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:885:        HomeTab.Favorites -> if (hasContentTarget) favoritesContentFocus else FocusRequester.Default
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:886:        HomeTab.Media -> if (selectedLibraryId == null && views.any { !(AppRuntime.prefs?.isViewHidden(it.id) ?: false) }) mediaLibraryContentFocus else FocusRequester.Default
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:887:        else -> FocusRequester.Default
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:897:            if (inputModeManager.inputMode == InputMode.Keyboard) runCatching { heroArtworkFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:918:                runCatching { navFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:979:                                    .fillMaxWidth().height(56.dp).focusProperties { up = heroArtworkFocus },
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:980:                                focusRequester = if (firstSectionKey == "empty") firstContentFocus else null,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1039:                        FocusSurface(modifier = Modifier.size(40.dp).focusRequester(libraryBackFocus).focusProperties { right = librarySortFocus }, corner = 20.dp, onClick = { selectedLibraryId = null; gridItems = emptyList() }) { focused ->
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1060:                                modifier = Modifier.height(40.dp).width(112.dp).focusRequester(librarySortFocus).focusProperties { left = libraryBackFocus },
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1104:                                                    .focusRequester(sortItemRequesters.getValue(key))
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1269:                                focusRequester = if (tab == HomeTab.Favorites && index == 0) favoritesContentFocus else null,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1337:                runCatching { removeFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1352:                        focusRequester = removeFocus,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1385:    navFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1386:    contentFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1419:    navFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1420:    contentFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1440:                .focusProperties { down = contentFocus }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1444:                        Key.DirectionDown -> runCatching { contentFocus.requestFocus() }.isSuccess
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1446:                            runCatching { navFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1613:    navFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1614:    contentFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1643:                    .then(if (active) Modifier.focusRequester(navFocus) else Modifier)
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1644:                    .focusProperties { down = contentFocus }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1795:    firstItemFocus: FocusRequester?,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1822:                    focusRequester = if (view == views.firstOrNull()) firstItemFocus else null,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1877:    firstItemFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1888:    val restoreFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1899:        runCatching { targetFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:1921:                        focusRequester = when (v.id) {
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2126:    artworkFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2127:    navFocus: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2231:    val thumbnailFocus = remember(itemIds) { itemIds.map { FocusRequester() } }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2271:            Box(Modifier.fillMaxSize().focusRequester(artworkFocus).focusProperties { up = navFocus }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2289:                    .focusRequester(artworkFocus)
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2290:                    .focusProperties { enter = { thumbnailFocus[homeHeroSelectedIndex(currentIndex, items.size)] } }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2305:                            .focusRequester(thumbnailFocus[index])
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2306:                            .focusProperties { up = navFocus }
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2408:    upFocus: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2409:    firstItemFocus: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt:2457:                    focusRequester = if (it == items.firstOrNull()) firstItemFocus else null,
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:50:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:51:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:128:    val inputFocus = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:147:    val historyRequesters = remember { mutableMapOf<String, FocusRequester>() }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:148:    history.forEach { historyRequesters.getOrPut(it) { FocusRequester() } }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:185:                runCatching { requester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:190:            if (!restored && searchGeneration.accepts(searchTicket)) runCatching { inputFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:201:        runCatching { inputFocus.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:411:                modifier = Modifier.weight(1f).widthIn(min = 0.dp).focusRequester(inputFocus)
app/src/main/java/com/lumina/tv/ui/screens/SearchScreen.kt:538:                                        .focusRequester(historyRequesters.getValue(entry))
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAbout.kt:27:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAbout.kt:74:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAbout.kt:75:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAbout.kt:90:    val requesters = remember(firstFocusRequester) {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAbout.kt:91:        rowKeys.mapIndexed { index, key -> key to if (index == 0) firstFocusRequester else FocusRequester() }.toMap()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:27:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:41:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:42:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:60:    val requesterCache = remember(firstFocusRequester) {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:61:        mutableMapOf("account:current-edit" to firstFocusRequester)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:63:    val requesters = rowKeys.associateWith { key -> requesterCache.getOrPut(key) { FocusRequester() } }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:78:            runCatching { requesters[target]?.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:83:        if (!restored) runCatching { firstFocusRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:152:                    focusRequester = requireNotNull(requesters["account:current-edit"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:182:                        focusRequester = requireNotNull(requesters["account:switch:$url"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:194:                        focusRequester = requireNotNull(requesters["account:edit:$url"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:214:                        focusRequester = requireNotNull(requesters["account:delete:$url"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:238:                    focusRequester = requireNotNull(requesters["account:save-current"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAccount.kt:250:                    focusRequester = requireNotNull(requesters["account:logout"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:20:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:34:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:35:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:63:            spec.key to if (spec.key == "appearance:baseTheme") firstFocusRequester else FocusRequester()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:102:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:121:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:147:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:166:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:180:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsAppearance.kt:194:                                focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:41:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:42:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:43:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:62:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:63:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:89:    val requesters = remember(firstFocusRequester) {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:90:        rowKeys.mapIndexed { index, key -> key to if (index == 0) firstFocusRequester else FocusRequester() }.toMap()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:132:                        .focusRequester(disclosureRequester)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:133:                        .focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:134:                            left = railRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:135:                            up = requesters.getValue("compat:bootLaunch")
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:140:                            if (sourcePreferencesExpanded) disclosureRequester.requestFocus()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:163:                    modifier = Modifier.focusProperties { canFocus = sourcePreferencesExpanded },
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:164:                    enter = expandVertically(),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsBackend.kt:165:                    exit = shrinkVertically(),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:22:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:61:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:62:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:77:                put(view.id, if (index == 0) firstFocusRequester else FocusRequester())
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:79:            put("home:show-all", if (views.isEmpty()) firstFocusRequester else FocusRequester())
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:80:            put("home:hide-all", FocusRequester())
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:123:                    focusRequester = requester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:139:                    focusRequester = requireNotNull(requesters["home:show-all"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsHome.kt:154:                    focusRequester = requireNotNull(requesters["home:hide-all"]),
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:30:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:31:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:32:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:63:    selectedRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:64:    contentRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:112:    requester: FocusRequester?,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:113:    contentRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:123:        .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:126:                Modifier.focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:127:                    right = contentRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:129:                        up = requester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsNavigation.kt:130:                        down = requester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsPlayback.kt:22:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsPlayback.kt:41:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsPlayback.kt:42:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsPlayback.kt:104:        rowKeys.mapIndexed { index, key -> key to if (index == 0) firstFocusRequester else FocusRequester() }.toMap()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:42:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:43:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:44:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:72:internal val LocalSettingsFocusKeys = staticCompositionLocalOf<MutableMap<String, FocusRequester>?> { null }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:112:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:113:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:116:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:117:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:124:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:145:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:146:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:149:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:150:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:163:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:195:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:196:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:199:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:200:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:212:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:263:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:264:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:267:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:268:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:275:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:327:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:328:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:331:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:332:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:339:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:361:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:362:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:366:    upRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:367:    downRequester: FocusRequester? = null,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:374:        focusRequester = focusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:424:    focusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:425:    leftRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:426:    upRequester: FocusRequester?,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:427:    downRequester: FocusRequester?,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:444:    DisposableEffect(focusKey, focusRequester, focusKeys) {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:445:        focusKeys?.set(focusKey, focusRequester)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:447:            if (focusKeys?.get(focusKey) === focusRequester) focusKeys.remove(focusKey)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:455:            .focusRequester(focusRequester)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:456:            .focusProperties {
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:457:                left = leftRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:458:                if (upRequester != null) up = upRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsRows.kt:459:                if (downRequester != null) down = downRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsSubtitles.kt:16:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsSubtitles.kt:26:    firstFocusRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsSubtitles.kt:27:    railRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsSubtitles.kt:41:        rowKeys.mapIndexed { index, key -> key to if (index == 0) firstFocusRequester else FocusRequester() }.toMap()
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:43:import androidx.compose.ui.focus.FocusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:44:import androidx.compose.ui.focus.focusProperties
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:45:import androidx.compose.ui.focus.focusRequester
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:76:    val railRequester = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:77:    val contentFirstRequester = remember { FocusRequester() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:80:    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:97:            runCatching { railRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:149:                            LocalSettingsFocusKeys provides focusRequesters,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:171:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:179:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:185:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:191:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:197:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:203:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:209:                                    firstFocusRequester = contentFirstRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:229:            runCatching { railRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:238:            if (focusEpoch == epochAtSwitch) runCatching { railRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:247:        val currentRequester = focusRequesters[key]
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:248:        val restored = currentRequester != null && runCatching { currentRequester.requestFocus() }.isSuccess
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:249:        if (!restored && focusEpoch == epochAtSwitch) runCatching { railRequester.requestFocus() }
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:258:    selectedRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:259:    contentRequester: FocusRequester,
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:274:                        .then(if (category == selectedCategory) Modifier.focusRequester(selectedRequester) else Modifier)
app/src/main/java/com/lumina/tv/ui/screens/settings\SettingsScreen.kt:275:                        .focusProperties { if (category == selectedCategory) right = contentRequester }
```
