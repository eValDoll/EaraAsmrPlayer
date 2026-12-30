package com.asmr.player.ui.search

import com.asmr.player.i18n.appString
import com.asmr.player.R

import com.asmr.player.ui.common.AlbumRowRasterCacheScope

import com.asmr.player.ui.common.LocalPageAnimationsActive

import com.asmr.player.domain.model.CollectedSearchSource
import com.asmr.player.ui.common.LocalTabletLayout
import com.asmr.player.ui.common.LocalMainHeaderPadding
import com.asmr.player.ui.common.progressiveHeaderContent

import com.asmr.player.translation.PageTranslationHost

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.asmr.player.domain.model.Album
import com.asmr.player.cache.ImageCacheEntryPoint
import com.asmr.player.cache.LazyListPreloader
import com.asmr.player.ui.library.albumListCoverSize
import com.asmr.player.cache.LazyStaggeredGridPreloader
import com.asmr.player.ui.common.ActiveDropdownMenuItem
import com.asmr.player.ui.common.CustomSearchBar
import com.asmr.player.ui.common.DeferredPageItem
import com.asmr.player.ui.common.EaraBrandedEmptyState
import com.asmr.player.ui.common.EaraLogoLoadingIndicator
import com.asmr.player.ui.common.LocalBottomOverlayPadding
import com.asmr.player.ui.common.albumCoverImageModel
import com.asmr.player.ui.common.albumStableKey
import com.asmr.player.ui.common.interruptScrollableFlingOnPointerDown
import com.asmr.player.ui.common.interruptOngoingScroll
import com.asmr.player.ui.common.clearFocusOnTapOutside
import com.asmr.player.ui.common.CollapsibleHeaderState
import com.asmr.player.ui.common.collapsibleHeaderUiState
import com.asmr.player.ui.common.consumeTapThrough
import com.asmr.player.ui.common.rememberCalmScrollableFlingBehavior
import com.asmr.player.ui.common.rememberCollapsibleHeaderState
import com.asmr.player.ui.common.rememberSaveablePrefetchedLazyListState
import com.asmr.player.ui.library.prepared.PreparedAlbumParagraphItem
import com.asmr.player.ui.library.prepared.PreparedAlbumParagraphs
import com.asmr.player.ui.common.shouldFadeInCover
import com.asmr.player.ui.common.withAddedBottomPadding
import com.asmr.player.ui.common.collectAsStateWhileActive
import com.asmr.player.ui.library.AlbumGridItem
import com.asmr.player.ui.library.AlbumGridItemSpacing
import com.asmr.player.ui.library.AlbumItem
import com.asmr.player.ui.library.AlbumListIconScope
import com.asmr.player.ui.library.AlbumMetaActionDialog
import com.asmr.player.ui.library.rememberAlbumMetaCopyAction
import com.asmr.player.ui.groups.AlbumGroupsViewModel
import com.asmr.player.ui.playlists.PlaylistsViewModel
import com.asmr.player.ui.settings.SettingsViewModel
import com.asmr.player.ui.theme.AsmrTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

internal const val SEARCH_INPUT_TAG = "search_input"
internal const val SEARCH_SCOPE_BUTTON_TAG = "search_scope_button"
internal const val SEARCH_SCOPE_OPTION_TAG_PREFIX = "search_scope_option"
internal const val SEARCH_SORT_BUTTON_TAG = "search_sort_button"
internal const val SEARCH_COLLECTED_SORT_OPTION_TAG_PREFIX = "search_collected_sort_option"
internal const val SEARCH_SORT_OPTION_TAG_PREFIX = "search_sort_option"
internal const val SEARCH_LANGUAGE_OPTION_TAG_PREFIX = "search_language_option"
internal const val SEARCH_HAS_SUBTITLE_OPTION_TAG = "search_has_subtitle_option"
internal const val SEARCH_ALL_AGES_OPTION_TAG = "search_all_ages_option"
internal const val SEARCH_CLEAR_BUTTON_TAG = "search_clear_button"
internal const val SEARCH_SUBMIT_BUTTON_TAG = "search_submit_button"
internal const val SEARCH_SUBMIT_SPINNER_TAG = "search_submit_spinner"
internal const val SEARCH_FIRST_PAGE_BUTTON_TAG = "search_first_page_button"
internal const val SEARCH_PREV_BUTTON_TAG = "search_prev_button"
internal const val SEARCH_NEXT_BUTTON_TAG = "search_next_button"
internal const val SEARCH_PAGINATION_TAG = "search_pagination"
internal const val SEARCH_CHROME_TAG = "search_chrome"
private val SearchChromeContentGap = 16.dp
private const val SearchPullRefreshFollowRatio = 0.86f
private val SearchPullRefreshSettleDistance = 68.dp
private val SearchPullRefreshMaxDistance = 112.dp
private const val SearchPullRefreshMinFeedbackMillis = 420L
private val SearchPullActionHintHeight = 58.dp
private val SearchPageHorizontalPadding = 8.dp
private const val SearchPullNextPageDragResistance = 0.82f
private const val SearchPullNextPageFollowRatio = 0.84f
private const val SearchPullStretchExtraRatio = 0.28f
private const val SearchPullNextPageVerticalBias = 1.25f
private val SearchPullNextPageTriggerDistance = 96.dp
private val SearchPullNextPageMaxDistance = 172.dp
private val SearchPullNextPageMaxLift = 108.dp
private val SearchPullNextPageReturnSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)
private val SearchResultPlacementSpring = spring<IntOffset>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow
)

private fun searchResultItemKey(album: Album): String {
    return "search-result:${albumStableKey(album)}"
}

internal fun searchResultScrollKey(success: SearchUiState.Success?): String {
    if (success == null) return "search-results:none"
    return buildString {
        append("search-results:")
        append(success.resultRevision)
        append(':')
        append(success.page)
        append(':')
        append(success.keyword)
        append(':')
        append(success.order.name)
        append(':')
        append(success.collectedSort.name)
        append(':')
        append(success.purchasedOnly)
        append(':')
        append(success.presaleOnly)
        append(':')
        append(success.chineseTranslatedOnly)
        append(':')
        append(success.collectedOnly)
        append(':')
        append(success.collectedSourceName)
        append(':')
        append(success.hasSubtitle)
        append(':')
        append(success.allAges)
        append(':')
        append(success.locale.orEmpty())
    }
}

private fun onlineDetailLoadingFor(album: Album, state: SearchUiState.Success): Boolean {
    if (state.collectedOnly && !state.purchasedOnly) {
        val workId = album.asmrOneWorkId ?: return false
        return workId in state.resolvingCollectedWorkIds
    }
    if (!state.isEnriching || state.purchasedOnly) return false
    val rj = album.rjCode.ifBlank { album.workId }.trim().uppercase()
    return rj.isNotBlank() && rj in state.enrichingRjCodes
}

internal enum class SearchResultSkeletonMode {
    None,
    DetailMetadata,
    LocalizedText;

    fun hideStats(album: Album, collectedOnly: Boolean) = this == DetailMetadata &&
        (collectedOnly || (album.releaseDate.isBlank() && album.priceJpy == 0 && album.ratingValue == null))

    fun hideCv(album: Album, collectedOnly: Boolean) = this == DetailMetadata && (collectedOnly || album.cv.isBlank())

    fun hideTags(album: Album, collectedOnly: Boolean) = this == LocalizedText ||
        (this == DetailMetadata && (collectedOnly || (album.tagDetails.isNullOrEmpty() && album.tags.isEmpty())))
}

internal fun searchResultSkeletonMode(
    onlineDetailLoading: Boolean,
    isRefreshingLocalizedText: Boolean
): SearchResultSkeletonMode {
    if (!onlineDetailLoading) return SearchResultSkeletonMode.None
    return if (isRefreshingLocalizedText) {
        SearchResultSkeletonMode.LocalizedText
    } else {
        SearchResultSkeletonMode.DetailMetadata
    }
}

private fun searchRubberBandOffset(
    dragPx: Float,
    triggerPx: Float,
    maxOffsetPx: Float,
    followRatio: Float
): Float {
    val clampedDrag = dragPx.coerceAtLeast(0f)
    val safeTrigger = triggerPx.coerceAtLeast(1f)
    val base = clampedDrag.coerceAtMost(safeTrigger) * followRatio
    val extra = (clampedDrag - safeTrigger).coerceAtLeast(0f) * SearchPullStretchExtraRatio
    return (base + extra).coerceIn(0f, maxOffsetPx)
}

internal data class SearchChromeLockState(
    val interactionLocked: Boolean,
    val filterControlsLocked: Boolean,
    val searchSubmitLocked: Boolean,
    val showSearchSpinner: Boolean
)

internal fun resolveSearchChromeLockState(uiState: SearchUiState): SearchChromeLockState {
    val success = uiState as? SearchUiState.Success
    val interactionLocked = success?.isBusy == true
    val requestLocked = uiState is SearchUiState.Loading || interactionLocked
    return SearchChromeLockState(
        interactionLocked = interactionLocked,
        filterControlsLocked = requestLocked,
        searchSubmitLocked = requestLocked,
        showSearchSpinner = interactionLocked
    )
}

@Composable
private fun SearchFilterIconView(
    icon: SearchFilterIcon,
    tint: Color,
    modifier: Modifier = Modifier
) {
    when (icon) {
        is SearchFilterIcon.Vector -> Icon(
            painter = rememberVectorPainter(icon.imageVector),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )

        is SearchFilterIcon.Drawable -> Icon(
            painter = painterResource(icon.resId),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    windowSizeClass: WindowSizeClass,
    isActive: Boolean = true,
    isDataActive: Boolean = isActive,
    onAlbumClick: (Album, Boolean, Boolean, Boolean) -> Unit,
    onOpenSearchAssist: (SearchAssistSearchRequest) -> Unit = {},
    submittedSearchKeyword: String = "",
    submittedSearchOrderName: String = SearchSortOption.Trend.name,
    submittedSearchPurchasedOnly: Boolean = false,
    submittedSearchPresaleOnly: Boolean = false,
    submittedSearchChineseTranslatedOnly: Boolean = false,
    submittedSearchCollectedOnly: Boolean = true,
    submittedSearchCollectedSourceName: String = CollectedSearchSource.AsmrOne.name,
    submittedSearchHasSubtitle: Boolean = false,
    submittedSearchAllAges: Boolean = false,
    submittedSearchCollectedSortName: String = SearchCollectedSortOption.ReleaseNew.name,
    submittedSearchLocale: String = "",
    submittedSearchSignal: Long = 0L,
    scrollToTopSignal: Long = 0L,
    onHorizontalPagerScrollLockChanged: (Boolean) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel()
) {
    PageTranslationHost(active = isActive && isDataActive, headerKey = "search") {
        SearchScreenContent(
            windowSizeClass = windowSizeClass,
            isActive = isActive,
            isDataActive = isDataActive,
            onAlbumClick = onAlbumClick,
            onOpenSearchAssist = onOpenSearchAssist,
            submittedSearchKeyword = submittedSearchKeyword,
            submittedSearchOrderName = submittedSearchOrderName,
            submittedSearchPurchasedOnly = submittedSearchPurchasedOnly,
            submittedSearchPresaleOnly = submittedSearchPresaleOnly,
            submittedSearchChineseTranslatedOnly = submittedSearchChineseTranslatedOnly,
            submittedSearchCollectedOnly = submittedSearchCollectedOnly,
            submittedSearchCollectedSourceName = submittedSearchCollectedSourceName,
            submittedSearchHasSubtitle = submittedSearchHasSubtitle,
            submittedSearchAllAges = submittedSearchAllAges,
            submittedSearchCollectedSortName = submittedSearchCollectedSortName,
            submittedSearchLocale = submittedSearchLocale,
            submittedSearchSignal = submittedSearchSignal,
            scrollToTopSignal = scrollToTopSignal,
            onHorizontalPagerScrollLockChanged = onHorizontalPagerScrollLockChanged,
            viewModel = viewModel,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
private fun SearchScreenContent(
    windowSizeClass: WindowSizeClass,
    isActive: Boolean = true,
    isDataActive: Boolean = isActive,
    onAlbumClick: (Album, Boolean, Boolean, Boolean) -> Unit,
    onOpenSearchAssist: (SearchAssistSearchRequest) -> Unit = {},
    submittedSearchKeyword: String = "",
    submittedSearchOrderName: String = SearchSortOption.Trend.name,
    submittedSearchPurchasedOnly: Boolean = false,
    submittedSearchPresaleOnly: Boolean = false,
    submittedSearchChineseTranslatedOnly: Boolean = false,
    submittedSearchCollectedOnly: Boolean = true,
    submittedSearchCollectedSourceName: String = CollectedSearchSource.AsmrOne.name,
    submittedSearchHasSubtitle: Boolean = false,
    submittedSearchAllAges: Boolean = false,
    submittedSearchCollectedSortName: String = SearchCollectedSortOption.ReleaseNew.name,
    submittedSearchLocale: String = "",
    submittedSearchSignal: Long = 0L,
    scrollToTopSignal: Long = 0L,
    onHorizontalPagerScrollLockChanged: (Boolean) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel()
) {
    LaunchedEffect(isActive, LocalConfiguration.current) {
        if (isActive) viewModel.refreshApplicationLocale()
    }
    var keyword by rememberSaveable { mutableStateOf("") }
    var purchasedOnly by rememberSaveable { mutableStateOf(false) }
    var presaleOnly by rememberSaveable { mutableStateOf(false) }
    var chineseTranslatedOnly by rememberSaveable { mutableStateOf(false) }
    var collectedOnly by rememberSaveable { mutableStateOf(true) }
    var collectedSourceName by rememberSaveable { mutableStateOf(CollectedSearchSource.AsmrOne.name) }
    var hasSubtitle by rememberSaveable { mutableStateOf(false) }
    var allAges by rememberSaveable { mutableStateOf(false) }
    var selectedCollectedSortName by rememberSaveable { mutableStateOf(SearchCollectedSortOption.ReleaseNew.name) }
    var selectedLocale by rememberSaveable { mutableStateOf("") }
    var selectedOrderName by rememberSaveable { mutableStateOf(SearchSortOption.Trend.name) }
    val selectedOrder = remember(selectedOrderName) {
        SearchSortOption.values().firstOrNull { it.name == selectedOrderName } ?: SearchSortOption.Trend
    }
    val selectedCollectedSort = remember(selectedCollectedSortName, collectedSourceName) {
        normalizedCollectedSort(collectedSourceName, SearchCollectedSortOption.fromName(selectedCollectedSortName))
    }
    val selectedFilter = remember(purchasedOnly, presaleOnly, chineseTranslatedOnly, collectedOnly, collectedSourceName) {
        SearchFilterOption.fromState(
            purchasedOnly = purchasedOnly,
            presaleOnly = presaleOnly,
            chineseTranslatedOnly = chineseTranslatedOnly,
            collectedOnly = collectedOnly,
            collectedSourceName = collectedSourceName
        )
    }
    val viewMode by viewModel.viewMode.collectAsStateWhileActive(isDataActive)
    val uiState by viewModel.uiState.collectAsStateWhileActive(isDataActive)
    val hotKeywordTerms by viewModel.hotKeywordTerms.collectAsStateWhileActive(isDataActive)
    val showHotKeywordFallback by viewModel.showHotKeywordFallback.collectAsStateWhileActive(isDataActive)
    val localizedKeywords = rememberLocalizedSearchKeywords(hotKeywordTerms)
    val hotKeywordCarouselItem = rememberSearchHotKeywordCarouselItem(
        terms = hotKeywordTerms,
        labels = localizedKeywords,
        showFallback = showHotKeywordFallback,
        isActive = isActive,
    )
    val success = uiState as? SearchUiState.Success
    val needsPageCount = success != null && success.lastPage == null
    LaunchedEffect(isActive, needsPageCount) {
        if (isActive && needsPageCount) viewModel.refreshPage()
    }
    val resultScrollKey = searchResultScrollKey(success)
    val listState = rememberSaveablePrefetchedLazyListState(stateKey = resultScrollKey)
    val gridState = rememberSaveable(resultScrollKey, saver = LazyStaggeredGridState.Saver) { LazyStaggeredGridState() }
    val tabletList = LocalTabletLayout.current.landscape && viewMode == 0
    val useSingleColumnList = viewMode == 0 && !tabletList
    val activeScroll: ScrollableState = if (useSingleColumnList) listState else gridState
    val colorScheme = AsmrTheme.colorScheme
    val copyMeta = rememberAlbumMetaCopyAction(viewModel.messageManager)
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val isCompact = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact
    val chromeState = rememberCollapsibleHeaderState()
    val chromeResetKey = remember(resultScrollKey, viewMode) { "$resultScrollKey:$viewMode" }
    var lastChromeResetKey by rememberSaveable { mutableStateOf(chromeResetKey) }

    var keywordSyncedFromState by rememberSaveable { mutableStateOf(false) }
    var optionsSyncedFromState by rememberSaveable { mutableStateOf(false) }
    var lastHandledSubmittedSearchSignal by rememberSaveable { mutableStateOf(0L) }
    var metaActionKeyword by rememberSaveable { mutableStateOf<String?>(null) }

    fun openMetaActions(value: String) {
        val normalized = value.trim()
        if (normalized.isNotBlank()) metaActionKeyword = normalized
    }

    LaunchedEffect(Unit) {
        viewModel.bootstrap(
            initialKeyword = keyword,
            initialPurchasedOnly = purchasedOnly,
            initialLocale = selectedLocale,
            initialCollectedOnly = collectedOnly,
            initialCollectedSourceName = collectedSourceName,
            initialCollectedSort = selectedCollectedSort,
            initialHasSubtitle = hasSubtitle,
            initialAllAges = allAges
        )
    }

    LaunchedEffect(isDataActive, viewModel) {
        if (isDataActive) viewModel.ensureHotKeywordTermsLoaded()
    }

    LaunchedEffect(isDataActive, success?.resultRevision, viewModel) {
        if (isDataActive) viewModel.refreshCollectionAvailability()
    }

    LaunchedEffect(success?.keyword) {
        val state = success ?: return@LaunchedEffect
        if (!keywordSyncedFromState) {
            keyword = state.keyword
            keywordSyncedFromState = true
        }
    }

    LaunchedEffect(
        selectedFilter,
        success?.pendingRequest,
        success?.order,
        success?.collectedSort,
        success?.purchasedOnly,
        success?.presaleOnly,
        success?.chineseTranslatedOnly,
        success?.collectedOnly,
        success?.collectedSourceName,
        success?.hasSubtitle,
        success?.allAges,
        success?.locale
    ) {
        val state = success ?: return@LaunchedEffect
        if (!optionsSyncedFromState || state.pendingRequest == null) {
            purchasedOnly = state.purchasedOnly
            presaleOnly = state.presaleOnly
            chineseTranslatedOnly = state.chineseTranslatedOnly
            collectedOnly = state.collectedOnly
            collectedSourceName = state.collectedSourceName
            hasSubtitle = state.hasSubtitle
            allAges = state.allAges
            selectedCollectedSortName = state.collectedSort.name
            selectedLocale = state.locale.orEmpty()
            selectedOrderName = state.order.name
            optionsSyncedFromState = true
        }
    }

    val chromeLockState = remember(uiState) { resolveSearchChromeLockState(uiState) }
    val interactionLocked = chromeLockState.interactionLocked
    val filterControlsLocked = chromeLockState.filterControlsLocked
    val searchSubmitLocked = chromeLockState.searchSubmitLocked
    val showSearchSpinner = chromeLockState.showSearchSpinner
    val highlightedPage = success?.page ?: 1
    val canGoPrev = success?.canGoPrev == true && !success.isSearching
    val canGoNext = success?.canGoNext == true && success.lastPage != null && !success.isSearching
    val chromeReservedHeightPx = when {
        chromeState.heightPx > 0f -> chromeState.heightPx
        success != null -> with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.toPx() }
        else -> with(androidx.compose.ui.platform.LocalDensity.current) { 80.dp.toPx() }
    }
    val topPadding = with(androidx.compose.ui.platform.LocalDensity.current) { chromeReservedHeightPx.toDp() } + SearchChromeContentGap + LocalMainHeaderPadding.current

    fun scrollResultsToTop() {
        activeScroll.interruptOngoingScroll(scope, MutatePriority.PreventUserInput)
        // 两种布局都保留回顶意图；未挂载的布局在下一次测量直接使用位置 0。
        listState.requestScrollToItem(0)
        gridState.requestScrollToItem(0)
    }

    fun goToPage(page: Int) {
        if (viewModel.goToPage(page)) scrollResultsToTop()
    }

    fun submitSearch() {
        if (searchSubmitLocked) return
        val nextKeyword = keyword.trim()
            .ifBlank { hotKeywordCarouselItem.keyword.orEmpty() }
        if (nextKeyword.isBlank()) return
        keyboardController?.hide()
        val accepted = viewModel.search(nextKeyword)
        if (!accepted) return
        keyword = nextKeyword
        scrollResultsToTop()
    }

    fun clearKeywordAndSearch() {
        if (searchSubmitLocked) return
        keyword = ""
        keyboardController?.hide()
        val accepted = viewModel.search("")
        if (!accepted) return
        scrollResultsToTop()
        chromeState.expand()
    }

    fun searchMetaKeyword(value: String) {
        if (searchSubmitLocked) {
            viewModel.messageManager.showInfo(appString(R.string.ui_the_search_is_being_processed_please_try_again))
            return
        }
        val normalized = value.trim()
        if (normalized.isBlank()) return
        keyboardController?.hide()
        val accepted = viewModel.search(
            keyword = normalized,
            order = selectedOrder,
            collectedSort = selectedCollectedSort,
            purchasedOnly = purchasedOnly,
            presaleOnly = presaleOnly,
            chineseTranslatedOnly = chineseTranslatedOnly,
            collectedOnly = collectedOnly,
            collectedSourceName = collectedSourceName,
            hasSubtitle = hasSubtitle,
            allAges = allAges,
            locale = selectedLocale
        )
        if (!accepted) return
        keyword = normalized
        scrollResultsToTop()
        chromeState.expand()
    }

    fun currentSearchAssistRequest(): SearchAssistSearchRequest {
        return SearchAssistSearchRequest(
            keyword = keyword,
            orderName = selectedOrder.name,
            purchasedOnly = purchasedOnly,
            presaleOnly = presaleOnly,
            chineseTranslatedOnly = chineseTranslatedOnly,
            collectedOnly = collectedOnly,
            collectedSourceName = collectedSourceName,
            hasSubtitle = hasSubtitle,
            allAges = allAges,
            collectedSortName = selectedCollectedSort.name,
            locale = selectedLocale
        )
    }

    LaunchedEffect(
        submittedSearchSignal,
        submittedSearchKeyword,
        submittedSearchOrderName,
        submittedSearchPurchasedOnly,
        submittedSearchPresaleOnly,
        submittedSearchChineseTranslatedOnly,
        submittedSearchCollectedOnly,
        submittedSearchCollectedSourceName,
        submittedSearchHasSubtitle,
        submittedSearchAllAges,
        submittedSearchCollectedSortName,
        submittedSearchLocale,
        searchSubmitLocked
    ) {
        if (
            submittedSearchSignal == 0L ||
            submittedSearchSignal == lastHandledSubmittedSearchSignal ||
            searchSubmitLocked
        ) {
            return@LaunchedEffect
        }
        val normalizedKeyword = submittedSearchKeyword.trim()
        if (searchSubmitLocked) return@LaunchedEffect
        val submittedOrder = SearchSortOption.values()
            .firstOrNull { it.name == submittedSearchOrderName }
            ?: SearchSortOption.Trend
        val submittedCollectedSort = SearchCollectedSortOption.fromName(submittedSearchCollectedSortName)
        keyboardController?.hide()
        val accepted = viewModel.search(
            keyword = normalizedKeyword,
            order = submittedOrder,
            collectedSort = submittedCollectedSort,
            purchasedOnly = submittedSearchPurchasedOnly,
            presaleOnly = submittedSearchPresaleOnly,
            chineseTranslatedOnly = submittedSearchChineseTranslatedOnly,
            collectedOnly = submittedSearchCollectedOnly,
            collectedSourceName = submittedSearchCollectedSourceName,
            hasSubtitle = submittedSearchHasSubtitle,
            allAges = submittedSearchAllAges,
            locale = submittedSearchLocale
        )
        if (!accepted) return@LaunchedEffect
        lastHandledSubmittedSearchSignal = submittedSearchSignal
        keyword = normalizedKeyword
        selectedOrderName = submittedOrder.name
        selectedCollectedSortName = submittedCollectedSort.name
        purchasedOnly = submittedSearchPurchasedOnly
        presaleOnly = submittedSearchPresaleOnly
        chineseTranslatedOnly = submittedSearchChineseTranslatedOnly
        collectedOnly = submittedSearchCollectedOnly
        collectedSourceName = submittedSearchCollectedSourceName
        hasSubtitle = submittedSearchHasSubtitle
        allAges = submittedSearchAllAges
        selectedLocale = submittedSearchLocale
        scrollResultsToTop()
        chromeState.expand()
    }

    val pullToRefreshState = rememberPullToRefreshState()
    var pullRefreshStartedAtMs by remember { mutableLongStateOf(0L) }
    val pullNextPageEnabled =
        success?.results?.isNotEmpty() == true &&
            canGoNext &&
            !interactionLocked &&
            !pullToRefreshState.isRefreshing
    val pullNextPageTriggerDistancePx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullNextPageTriggerDistance.toPx() }
    val pullNextPageMaxDistancePx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullNextPageMaxDistance.toPx() }
    val pullNextPageMaxLiftPx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullNextPageMaxLift.toPx() }
    var pullNextPageDragPx by remember(resultScrollKey, viewMode) { mutableFloatStateOf(0f) }
    var pullNextPageGestureActive by remember(resultScrollKey, viewMode) { mutableStateOf(false) }
    var pullNextPageReturnInProgress by remember(resultScrollKey, viewMode) { mutableStateOf(false) }
    var pullNextPageRequestAfterReturn by remember(resultScrollKey, viewMode) { mutableStateOf(false) }
    var searchPointerPressed by remember(resultScrollKey, viewMode) { mutableStateOf(false) }
    val pullNextPageArmed = pullNextPageDragPx >= pullNextPageTriggerDistancePx
    val pullNextPageGestureEnabled = pullNextPageEnabled && !pullNextPageReturnInProgress
    val latestPullNextPageEnabled = rememberUpdatedState(pullNextPageGestureEnabled)
    val latestIsAtBottom = rememberUpdatedState(
        if (useSingleColumnList) !listState.canScrollForward else !gridState.canScrollForward
    )
    val latestPullNextPageTriggerDistancePx = rememberUpdatedState(pullNextPageTriggerDistancePx)
    val latestPullNextPageMaxDistancePx = rememberUpdatedState(pullNextPageMaxDistancePx)
    val latestRequestNextPage = rememberUpdatedState { goToPage(highlightedPage + 1) }
    val pullNextPageVisualTargetPx = remember(
        pullNextPageDragPx,
        pullNextPageTriggerDistancePx,
        pullNextPageMaxDistancePx,
        pullNextPageMaxLiftPx
    ) {
        searchRubberBandOffset(
            dragPx = pullNextPageDragPx,
            triggerPx = pullNextPageTriggerDistancePx,
            maxOffsetPx = pullNextPageMaxLiftPx,
            followRatio = SearchPullNextPageFollowRatio
        )
    }
    val pullNextPageVisualOffsetState = animateFloatAsState(
        targetValue = pullNextPageVisualTargetPx,
        animationSpec = if (pullNextPageGestureActive) {
            snap()
        } else {
            SearchPullNextPageReturnSpring
        },
        finishedListener = { settledOffset ->
            // 翻页请求必须等待回落动画完整结束，避免松手瞬间跳页。
            if (settledOffset <= 0.5f && pullNextPageReturnInProgress) {
                val shouldRequestNextPage = pullNextPageRequestAfterReturn
                pullNextPageRequestAfterReturn = false
                pullNextPageReturnInProgress = false
                if (shouldRequestNextPage) {
                    latestRequestNextPage.value()
                }
            }
        },
        label = "searchPullNextPageOffset"
    )
    val pullNextPageVisualOffsetPx by pullNextPageVisualOffsetState
    val pullNextPageProgress =
        (pullNextPageVisualOffsetPx / pullNextPageMaxLiftPx).coerceIn(0f, 1f)
    val finishPullNextPageGesture = rememberUpdatedState finish@{
        if (
            pullNextPageReturnInProgress &&
                !pullNextPageGestureActive &&
                pullNextPageDragPx <= 0f
        ) {
            return@finish
        }
        val hasPullOffset = pullNextPageDragPx > 0f
        val shouldTrigger =
            hasPullOffset &&
            latestPullNextPageEnabled.value &&
                pullNextPageDragPx >= latestPullNextPageTriggerDistancePx.value
        pullNextPageGestureActive = false
        pullNextPageRequestAfterReturn = shouldTrigger
        pullNextPageReturnInProgress = hasPullOffset
        pullNextPageDragPx = 0f
    }
    val refreshGestureEnabled = !pullToRefreshState.isRefreshing
    val topPaddingPx = with(androidx.compose.ui.platform.LocalDensity.current) { topPadding.toPx() }
    val pullActionHintHeightPx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullActionHintHeight.toPx() }
    val pullRefreshSettleDistancePx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullRefreshSettleDistance.toPx() }
    val pullRefreshMaxDistancePx =
        with(androidx.compose.ui.platform.LocalDensity.current) { SearchPullRefreshMaxDistance.toPx() }
    val pullContentOffsetTargetPx = (
        if (pullToRefreshState.isRefreshing) {
            pullRefreshSettleDistancePx
        } else {
            searchRubberBandOffset(
                dragPx = pullToRefreshState.verticalOffset,
                triggerPx = pullToRefreshState.positionalThreshold
                    .takeIf { it > 0f }
                    ?: pullRefreshSettleDistancePx,
                maxOffsetPx = pullRefreshMaxDistancePx,
                followRatio = SearchPullRefreshFollowRatio
            )
        }
        ).coerceIn(
        minimumValue = 0f,
        maximumValue = pullRefreshMaxDistancePx
    )
    val pullContentOffsetState = animateFloatAsState(
        targetValue = pullContentOffsetTargetPx,
        animationSpec = if (
            searchPointerPressed &&
                pullToRefreshState.progress > 0f &&
                !pullToRefreshState.isRefreshing
        ) {
            snap()
        } else {
            spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "searchPullContentOffset"
    )
    val pullContentOffsetPx by pullContentOffsetState
    val pullRefreshProgress =
        if (pullToRefreshState.isRefreshing) {
            1f
        } else {
            val threshold = pullToRefreshState.positionalThreshold
                .takeIf { it > 0f }
                ?: pullRefreshSettleDistancePx
            (pullContentOffsetPx / threshold).coerceIn(0f, 1f)
        }
    val pullRefreshArmed = pullToRefreshState.progress >= 1f
    val pullRefreshHintVisible = pullContentOffsetPx > 1f || pullToRefreshState.isRefreshing
    val pullNextPageHintVisible = pullNextPageVisualOffsetPx > 1f
    val pullRefreshHintHeightPx = pullContentOffsetPx.coerceIn(0f, pullActionHintHeightPx)
    val pullRefreshHintHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        pullRefreshHintHeightPx.toDp()
    }
    val pullNextRevealHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        pullNextPageVisualOffsetPx.toDp()
    }
    val pullRefreshHintEdgeOffsetPx = topPaddingPx + pullContentOffsetPx - pullRefreshHintHeightPx
    val latestKeyword by rememberUpdatedState(keyword)
    val latestHorizontalPagerScrollLockChanged = rememberUpdatedState(onHorizontalPagerScrollLockChanged)
    fun stopActiveScroll() {
        if (!pullNextPageReturnInProgress) {
            pullNextPageDragPx = 0f
            pullNextPageGestureActive = false
            pullNextPageRequestAfterReturn = false
            latestHorizontalPagerScrollLockChanged.value(false)
        }
        activeScroll.interruptOngoingScroll(scope)
    }
    LaunchedEffect(pullToRefreshState.isRefreshing) {
        if (!pullToRefreshState.isRefreshing) {
            pullRefreshStartedAtMs = 0L
            return@LaunchedEffect
        }
        pullRefreshStartedAtMs = android.os.SystemClock.elapsedRealtime()
        when (val state = uiState) {
            is SearchUiState.Success -> {
                if (state.isBusy) {
                    pullToRefreshState.endRefresh()
                } else {
                    viewModel.refreshPage()
                }
            }

            is SearchUiState.Loading -> Unit
            else -> viewModel.search(latestKeyword)
        }
    }
    LaunchedEffect(uiState) {
        if (!pullToRefreshState.isRefreshing) return@LaunchedEffect
        val canEnd = when (val state = uiState) {
            is SearchUiState.Success -> !state.isBusy
            is SearchUiState.Loading -> false
            else -> true
        }
        if (canEnd) {
            val elapsedMillis = android.os.SystemClock.elapsedRealtime() - pullRefreshStartedAtMs
            val remainingFeedbackMillis =
                (SearchPullRefreshMinFeedbackMillis - elapsedMillis).coerceAtLeast(0L)
            if (remainingFeedbackMillis > 0L) delay(remainingFeedbackMillis)
            if (pullToRefreshState.isRefreshing) pullToRefreshState.endRefresh()
        }
    }
    LaunchedEffect(resultScrollKey, pullNextPageEnabled) {
        if (!pullNextPageEnabled) {
            pullNextPageDragPx = 0f
            pullNextPageGestureActive = false
            pullNextPageRequestAfterReturn = false
            pullNextPageReturnInProgress = false
            latestHorizontalPagerScrollLockChanged.value(false)
        }
    }
    LaunchedEffect(
        pullNextPageDragPx > 0f,
        pullNextPageGestureActive,
        pullNextPageReturnInProgress
    ) {
        latestHorizontalPagerScrollLockChanged.value(
            pullNextPageDragPx > 0f ||
                pullNextPageGestureActive ||
                pullNextPageReturnInProgress
        )
    }
    LaunchedEffect(Unit) {
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            latestHorizontalPagerScrollLockChanged.value(false)
        }
    }
    LaunchedEffect(chromeResetKey) {
        if (lastChromeResetKey != chromeResetKey) {
            chromeState.expand()
            lastChromeResetKey = chromeResetKey
        }
    }
    LaunchedEffect(listState, useSingleColumnList) {
        if (!useSingleColumnList) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop ->
                if (atTop) chromeState.expand()
            }
    }
    LaunchedEffect(gridState, useSingleColumnList) {
        if (useSingleColumnList) return@LaunchedEffect
        snapshotFlow {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
        }
            .distinctUntilChanged()
            .collect { atTop ->
                if (atTop) chromeState.expand()
            }
    }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal == 0L) return@LaunchedEffect
        pullNextPageDragPx = 0f
        pullNextPageGestureActive = false
        pullNextPageRequestAfterReturn = false
        pullNextPageReturnInProgress = false
        when {
            useSingleColumnList -> {
                runCatching { listState.stopScroll(MutatePriority.PreventUserInput) }
                runCatching { listState.scrollToItem(0) }
            }
            else -> {
                runCatching { gridState.stopScroll(MutatePriority.PreventUserInput) }
                runCatching { gridState.scrollToItem(0) }
            }
        }
        chromeState.expand()
    }
    LaunchedEffect(isActive, useSingleColumnList) {
        if (isActive) return@LaunchedEffect
        activeScroll.interruptOngoingScroll(this, MutatePriority.PreventUserInput)
        pullNextPageDragPx = 0f
        pullNextPageGestureActive = false
        pullNextPageRequestAfterReturn = false
        pullNextPageReturnInProgress = false
        latestHorizontalPagerScrollLockChanged.value(false)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        contentColor = colorScheme.onBackground
    ) { padding ->
        Box(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val searchContentModifier = if (isCompact || LocalTabletLayout.current.isTablet) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = 800.dp)
                    .fillMaxWidth()
            }
            Box(
                modifier = searchContentModifier
                    .interruptScrollableFlingOnPointerDown { stopActiveScroll() }
                    .progressiveHeaderContent()
            ) {
                CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(resultScrollKey, viewMode) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                searchPointerPressed = true
                                var trackedPointerId = down.id
                                var previousPosition = down.position
                                var dragFromDown = Offset.Zero
                                var pullNextGestureActive = false
                                var horizontalGestureActive = false
                                val touchSlop = viewConfiguration.touchSlop
                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change =
                                        event.changes.firstOrNull { it.id == trackedPointerId }
                                            ?: event.changes.firstOrNull()
                                    if (change != null) {
                                        trackedPointerId = change.id
                                        val positionDelta = change.position - previousPosition
                                        previousPosition = change.position
                                        if (!pullNextGestureActive && !horizontalGestureActive) {
                                            dragFromDown += positionDelta
                                            val isPastTouchSlop = dragFromDown.getDistance() > touchSlop
                                            if (isPastTouchSlop) {
                                                horizontalGestureActive =
                                                    dragFromDown.x.absoluteValue >=
                                                        dragFromDown.y.absoluteValue * SearchPullNextPageVerticalBias
                                                pullNextGestureActive =
                                                    !horizontalGestureActive &&
                                                        dragFromDown.y < 0f &&
                                                        dragFromDown.y.absoluteValue >=
                                                        dragFromDown.x.absoluteValue * SearchPullNextPageVerticalBias &&
                                                        latestIsAtBottom.value &&
                                                        latestPullNextPageEnabled.value
                                                if (pullNextGestureActive) {
                                                    pullNextPageGestureActive = true
                                                    latestHorizontalPagerScrollLockChanged.value(true)
                                                }
                                            }
                                        }
                                        val deltaY = positionDelta.y
                                        when {
                                            horizontalGestureActive -> Unit

                                            !latestPullNextPageEnabled.value -> {
                                                if (pullNextPageDragPx != 0f) {
                                                    pullNextPageDragPx = 0f
                                                }
                                                pullNextPageGestureActive = false
                                            }

                                            deltaY < 0f && latestIsAtBottom.value && pullNextGestureActive -> {
                                                val delta = (-deltaY) * SearchPullNextPageDragResistance
                                                pullNextPageDragPx =
                                                    (pullNextPageDragPx + delta)
                                                        .coerceIn(0f, latestPullNextPageMaxDistancePx.value)
                                                latestHorizontalPagerScrollLockChanged.value(true)
                                                change.consume()
                                            }

                                            deltaY > 0f && (pullNextPageDragPx > 0f || pullNextGestureActive) -> {
                                                pullNextPageDragPx =
                                                    (pullNextPageDragPx - deltaY).coerceAtLeast(0f)
                                                if (pullNextPageDragPx == 0f) {
                                                    pullNextGestureActive = false
                                                    pullNextPageGestureActive = false
                                                    latestHorizontalPagerScrollLockChanged.value(false)
                                                }
                                                change.consume()
                                            }

                                            pullNextGestureActive -> {
                                                change.consume()
                                            }

                                            !latestIsAtBottom.value && pullNextPageDragPx > 0f -> {
                                                pullNextPageDragPx = 0f
                                                pullNextPageGestureActive = false
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                searchPointerPressed = false
                                finishPullNextPageGesture.value()
                            }
                        }
                        .then(
                            if (refreshGestureEnabled) {
                                Modifier.nestedScroll(pullToRefreshState.nestedScrollConnection)
                            } else {
                                Modifier
                            }
                        )
                            .clipToBounds()
                    ) {
                    if (pullRefreshHintVisible) {
                        SearchPullActionHint(
                            progress = pullRefreshProgress,
                            active = pullToRefreshState.isRefreshing,
                            armed = pullRefreshArmed,
                            direction = if (pullRefreshArmed) {
                                SearchPullActionDirection.Up
                            } else {
                                SearchPullActionDirection.Down
                            },
                            idleText = appString(R.string.ui_pull_down_to_refresh),
                            armedText = appString(R.string.ui_release_to_refresh),
                            activeText = appString(R.string.ui_refreshing),
                            height = pullRefreshHintHeight,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .graphicsLayer {
                                    alpha = pullRefreshProgress.coerceIn(0f, 1f)
                                    translationY = pullRefreshHintEdgeOffsetPx
                                }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clearFocusOnTapOutside()
                            .graphicsLayer {
                                translationY = pullContentOffsetState.value - pullNextPageVisualOffsetState.value
                            }
                    ) {
                        when (val state = uiState) {
                        is SearchUiState.Loading -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(
                                    state = rememberScrollState(),
                                    flingBehavior = rememberCalmScrollableFlingBehavior()
                                )
                                .padding(top = topPadding),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            EaraLogoLoadingIndicator(tint = colorScheme.primary)
                        }

                        is SearchUiState.Success -> {
                            if (state.results.isEmpty()) {
                                EaraBrandedEmptyState(
                                    sectionTitle = appString(R.string.ui_search),
                                    headline = if (state.keyword.isBlank()) appString(R.string.ui_no_search_results_yet) else appString(R.string.ui_no_matching_results_found),
                                    sectionIcon = Icons.Rounded.Search,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        top = topPadding,
                                        bottom = LocalBottomOverlayPadding.current + 24.dp
                                    )
                                )
                            } else if (useSingleColumnList) {
                                val app = LocalContext.current.applicationContext
                                val cacheManager = remember(app) {
                                    EntryPointAccessors.fromApplication(app, ImageCacheEntryPoint::class.java)
                                        .imageCacheManager()
                                }
                                val density = LocalDensity.current
                                val screenWidthDp = LocalConfiguration.current.screenWidthDp
                                val listItemHeight = albumListCoverSize(screenWidthDp)
                                val coverPx = remember(listItemHeight, density) { with(density) { listItemHeight.roundToPx() } }
                                val preloadSize = remember(coverPx) { IntSize(coverPx, coverPx) }
                                val coverFadeInState = remember(listState) {
                                    derivedStateOf {
                                        shouldFadeInCover(listState.isScrollInProgress)
                                    }
                                }
                                LazyListPreloader(
                                    state = listState,
                                    itemCount = state.results.size,
                                    enabled = isActive,
                                    preloadNext = 24,
                                    preloadSize = preloadSize,
                                    cacheManagerProvider = { cacheManager },
                                    modelAt = { idx ->
                                        state.results.getOrNull(idx)?.let { albumCoverImageModel(it) }
                                    }
                                )
                                AlbumRowRasterCacheScope(
                                    transformIsIdentity = { pullContentOffsetState.value - pullNextPageVisualOffsetState.value == 0f },
                                ) {
                                    AlbumListIconScope {
                                        PreparedAlbumParagraphs(
                                            listState = listState,
                                            active = isActive && isDataActive,
                                            dataKey = state.results,
                                            itemAtLazyIndex = { index ->
                                                state.results.getOrNull(index)?.let { album ->
                                                    PreparedAlbumParagraphItem(searchResultItemKey(album), album)
                                                }
                                            },
                                        ) {
                                            LazyColumn(
                                                state = listState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .nestedScroll(chromeState.nestedScrollConnection),
                                                flingBehavior = rememberCalmScrollableFlingBehavior(),
                                                contentPadding = PaddingValues(top = topPadding, bottom = 8.dp)
                                                    .withAddedBottomPadding(LocalBottomOverlayPadding.current)
                                            ) {
                                                lazyItemsIndexed(
                                                    items = state.results,
                                                    key = { _, album -> searchResultItemKey(album) },
                                                    contentType = { _, _ -> "album" }
                                                ) { _, album ->
                                                    DeferredPageItem(placeholder = {
                                                        Spacer(Modifier.fillMaxWidth().height(
                                                            albumListCoverSize(LocalConfiguration.current.screenWidthDp) + 12.dp
                                                        ))
                                                    }) {
                                                        val onlineDetailLoading = onlineDetailLoadingFor(album, state)
                                                        val skeletonMode = searchResultSkeletonMode(
                                                            onlineDetailLoading = onlineDetailLoading,
                                                            isRefreshingLocalizedText = state.isRefreshingLocalizedText
                                                        )
                                                        val rj = album.rjCode.ifBlank { album.workId }.trim().uppercase()
                                                        val hasResolvedDetail = rj.isNotBlank() && rj in state.enrichedDetailRjCodes
                                                        val itemPurchasedOnly = state.purchasedOnly
                                                        val itemCollectedOnly = state.collectedOnly
                                                        val preparedItemKey = searchResultItemKey(album)
                                                        AlbumItem(
                                                            album = album,
                                                            preparedItemKey = remember(preparedItemKey) { preparedItemKey },
                                                            onClick = { onAlbumClick(album, itemPurchasedOnly, itemCollectedOnly, hasResolvedDetail) },
                                                            modifier = Modifier.animateItem(
                                                                fadeInSpec = null,
                                                                placementSpec = if (LocalPageAnimationsActive.current) SearchResultPlacementSpring else null,
                                                                fadeOutSpec = null,
                                                            ),
                                                            onlineDetailLoading = skeletonMode.hideStats(album, state.collectedOnly),
                                                            onlineTitleLoading =
                                                                skeletonMode == SearchResultSkeletonMode.LocalizedText,
                                                            onlineCvLoading = skeletonMode.hideCv(album, state.collectedOnly),
                                                            onlineTagsLoading = skeletonMode.hideTags(album, state.collectedOnly),
                                                            showCollectedIndicator = !state.collectedOnly,
                                                            showStatsPlaceholders = true,
                                                            coverFadeInState = coverFadeInState,
                                                            coverReloadKey = state.resultRevision,
                                                            onRjLongClick = ::openMetaActions,
                                                            onCircleLongClick = ::openMetaActions,
                                                            onCvLongClick = ::openMetaActions,
                                                            onTagLongClick = ::openMetaActions,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                val app = LocalContext.current.applicationContext
                                val cacheManager = remember(app) {
                                    EntryPointAccessors.fromApplication(app, ImageCacheEntryPoint::class.java)
                                        .imageCacheManager()
                                }
                                val density = LocalDensity.current
                                val gridCellSize = if (tabletList) 360.dp else if (LocalTabletLayout.current.isTablet) 176.dp else if (isCompact) 150.dp else 200.dp
                                val gridCoverPx = remember(gridCellSize, density) { with(density) { (if (tabletList) 152.dp else gridCellSize).roundToPx() } }
                                val gridPreloadSize = remember(gridCoverPx) { IntSize(gridCoverPx, gridCoverPx) }
                                val coverFadeInState = remember(gridState) {
                                    derivedStateOf {
                                        shouldFadeInCover(gridState.isScrollInProgress)
                                    }
                                }
                                LazyStaggeredGridPreloader(
                                    state = gridState,
                                    itemCount = state.results.size,
                                    enabled = isActive,
                                    preloadNext = 24,
                                    preloadSize = gridPreloadSize,
                                    cacheManagerProvider = { cacheManager },
                                    modelAt = { idx ->
                                        state.results.getOrNull(idx)?.let { albumCoverImageModel(it) }
                                    }
                                )
                                LazyVerticalStaggeredGrid(
                                    columns = StaggeredGridCells.Adaptive(gridCellSize),
                                    state = gridState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .nestedScroll(chromeState.nestedScrollConnection),
                                    flingBehavior = rememberCalmScrollableFlingBehavior(),
                                    contentPadding = PaddingValues(
                                        top = topPadding,
                                        start = SearchPageHorizontalPadding,
                                        end = SearchPageHorizontalPadding,
                                        bottom = 16.dp
                                    ).withAddedBottomPadding(LocalBottomOverlayPadding.current),
                                    horizontalArrangement = Arrangement.spacedBy(AlbumGridItemSpacing),
                                    verticalItemSpacing = AlbumGridItemSpacing
                                ) {
                                    items(
                                        state.results.size,
                                        key = { index -> searchResultItemKey(state.results[index]) },
                                        contentType = { "albumGrid" }
                                    ) { index ->
                                        DeferredPageItem(placeholder = {
                                            Column {
                                                Spacer(Modifier.fillMaxWidth().aspectRatio(1f))
                                                Spacer(Modifier.height(168.dp))
                                            }
                                        }) {
                                            val album = state.results[index]
                                            val onlineDetailLoading = onlineDetailLoadingFor(album, state)
                                            val skeletonMode = searchResultSkeletonMode(
                                                onlineDetailLoading = onlineDetailLoading,
                                                isRefreshingLocalizedText = state.isRefreshingLocalizedText
                                            )
                                            val rj = album.rjCode.ifBlank { album.workId }.trim().uppercase()
                                            val hasResolvedDetail = rj.isNotBlank() && rj in state.enrichedDetailRjCodes
                                            val itemPurchasedOnly = state.purchasedOnly
                                            val itemCollectedOnly = state.collectedOnly
                                            AlbumGridItem(
                                                horizontal = tabletList,
                                                album = album,
                                                onClick = { onAlbumClick(album, itemPurchasedOnly, itemCollectedOnly, hasResolvedDetail) },
                                                modifier = Modifier.animateItem(
                                                    fadeInSpec = null,
                                                    placementSpec = if (LocalPageAnimationsActive.current) SearchResultPlacementSpring else null,
                                                    fadeOutSpec = null,
                                                ),
                                                onlineDetailLoading = skeletonMode.hideStats(album, state.collectedOnly),
                                                onlineTitleLoading =
                                                    skeletonMode == SearchResultSkeletonMode.LocalizedText,
                                                onlineCvLoading = skeletonMode.hideCv(album, state.collectedOnly),
                                                onlineTagsLoading = skeletonMode.hideTags(album, state.collectedOnly),
                                                showCollectedIndicator = !state.collectedOnly,
                                                showStatsPlaceholders = true,
                                                coverFadeInState = coverFadeInState,
                                                coverReloadKey = state.resultRevision,
                                                onRjLongClick = ::openMetaActions,
                                                onCircleLongClick = ::openMetaActions,
                                                onCvLongClick = ::openMetaActions,
                                                onTagLongClick = ::openMetaActions,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        is SearchUiState.Error -> EaraBrandedEmptyState(
                            sectionTitle = appString(R.string.ui_search),
                            headline = appString(R.string.ui_there_s_something_wrong_with_the_network_connection),
                            sectionIcon = Icons.Rounded.WifiOff,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = topPadding,
                                bottom = LocalBottomOverlayPadding.current + 24.dp
                            ),
                            footer = {
                                FilledTonalButton(
                                    onClick = { viewModel.retry() },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colorScheme.primaryContainer,
                                        contentColor = colorScheme.onPrimaryContainer
                                    )
                                ) {
                                    Text(androidx.compose.ui.res.stringResource(R.string.ui_retry))
                                }
                            }
                        )

                        else -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(
                                    state = rememberScrollState(),
                                    flingBehavior = rememberCalmScrollableFlingBehavior()
                                )
                        ) {}
                        }
                    }

                    if (pullNextPageHintVisible) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = LocalBottomOverlayPadding.current)
                                .fillMaxWidth()
                                .height(pullNextRevealHeight)
                                .clipToBounds()
                                .graphicsLayer {
                                    alpha = pullNextPageProgress.coerceIn(0f, 1f)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SearchPullActionHint(
                                progress = pullNextPageProgress,
                                active = pullNextPageRequestAfterReturn,
                                armed = pullNextPageArmed,
                                direction = if (pullNextPageArmed) {
                                    SearchPullActionDirection.Down
                                } else {
                                    SearchPullActionDirection.Up
                                },
                                idleText = appString(R.string.ui_pull_up_next_page),
                                armedText = appString(R.string.ui_let_go_and_turn_the_page),
                                activeText = appString(R.string.ui_turning_pages)
                            )
                        }
                    }
                    }
                }

                SearchChrome(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = LocalMainHeaderPadding.current),
                    keyword = localizedKeywords[keyword] ?: keyword,
                    onKeywordChange = { keyword = it },
                    placeholder = hotKeywordCarouselItem.placeholder,
                    searchFieldReadOnly = true,
                    onSearchFieldClick = { onOpenSearchAssist(currentSearchAssistRequest()) },
                    selectedFilter = selectedFilter,
                    selectedOrder = selectedOrder,
                    selectedCollectedSort = selectedCollectedSort,
                    hasSubtitle = hasSubtitle,
                    allAges = allAges,
                    selectedLocale = selectedLocale,
                    filterControlsLocked = filterControlsLocked,
                    searchSubmitLocked = searchSubmitLocked,
                    showSearchSpinner = showSearchSpinner,
                    showPagination = success != null,
                    page = highlightedPage,
                    lastPage = success?.lastPage,
                    canGoPrev = canGoPrev,
                    canGoNext = canGoNext,
                    controlsLocked = interactionLocked || !isActive,
                    chromeState = chromeState,
                    onMeasured = { size: IntSize -> chromeState.updateHeight(size.height.toFloat()) },
                    onSearchSubmit = { submitSearch() },
                    onClearKeyword = { clearKeywordAndSearch() },
                    onOptionsChanged = { options ->
                        val option = options.scope
                        val resultSetOptionsChanged =
                            option != selectedFilter ||
                                options.order != selectedOrder ||
                                options.collectedSort != selectedCollectedSort ||
                                options.hasSubtitle != hasSubtitle ||
                                options.allAges != allAges
                        val accepted = viewModel.updateSearchOptions(
                            order = options.order,
                            collectedSort = options.collectedSort,
                            purchasedOnly = option.isPurchasedOnly,
                            presaleOnly = option.isPresaleOnly,
                            chineseTranslatedOnly = option.isChineseTranslated,
                            collectedOnly = option.isCollectedOnly,
                            collectedSourceName = option.collectedSource.name,
                            hasSubtitle = options.hasSubtitle,
                            allAges = options.allAges,
                            locale = options.locale
                        )
                        if (accepted) {
                            purchasedOnly = option.isPurchasedOnly
                            presaleOnly = option.isPresaleOnly
                            chineseTranslatedOnly = option.isChineseTranslated
                            collectedOnly = option.isCollectedOnly
                            collectedSourceName = option.collectedSource.name
                            selectedOrderName = options.order.name
                            selectedCollectedSortName = options.collectedSort.name
                            hasSubtitle = options.hasSubtitle
                            allAges = options.allAges
                            selectedLocale = options.locale
                            if (resultSetOptionsChanged) {
                                scrollResultsToTop()
                                chromeState.expand()
                            }
                        }
                    },
                    onGoToPage = ::goToPage
                )
            }
        }
    }

    metaActionKeyword?.let { targetKeyword ->
        val playlistsViewModel: PlaylistsViewModel = hiltViewModel()
        val albumGroupsViewModel: AlbumGroupsViewModel = hiltViewModel()
        val settingsViewModel: SettingsViewModel = hiltViewModel()
        val searchBlockedKeywords by settingsViewModel.searchBlockedKeywords.collectAsStateWhileActive(isDataActive)
        AlbumMetaActionDialog(
            keyword = targetKeyword,
            onDismissRequest = { metaActionKeyword = null },
            onSearch = ::searchMetaKeyword,
            onCreatePlaylist = playlistsViewModel::createPlaylist,
            onCreateGroup = albumGroupsViewModel::createGroup,
            onAddBlockedKeyword = { value ->
                val normalized = value.trim()
                if (normalized.isNotBlank()) {
                    val exists = searchBlockedKeywords.any { it.equals(normalized, ignoreCase = true) }
                    settingsViewModel.addSearchBlockedKeyword(normalized)
                    if (exists) {
                        viewModel.messageManager.showInfo(appString(R.string.ui_blocked_word_already_exists, normalized))
                    } else {
                        viewModel.messageManager.showSuccess(appString(R.string.ui_blocked_word_added, normalized))
                    }
                }
            },
            onCopy = { copyMeta(appString(R.string.ui_content), it) },
        )
    }
}


private enum class SearchPullActionDirection {
    Down,
    Up
}

@Composable
private fun SearchPullActionHint(
    progress: Float,
    active: Boolean,
    armed: Boolean,
    direction: SearchPullActionDirection,
    idleText: String,
    armedText: String,
    activeText: String,
    height: Dp = SearchPullActionHintHeight,
    modifier: Modifier = Modifier
) {
    val colorScheme = AsmrTheme.colorScheme
    val resolvedProgress = progress.coerceIn(0f, 1f)
    val iconScale by animateFloatAsState(
        targetValue = if (armed || active) 1.08f else 0.88f + resolvedProgress * 0.12f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "search_pull_action_icon_scale"
    )
    val tint = if (armed || active) colorScheme.primary else colorScheme.textSecondary
    val label = when {
        active -> activeText
        armed -> armedText
        else -> idleText
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (active) {
                EaraLogoLoadingIndicator(
                    size = 18.dp,
                    tint = colorScheme.primary,
                    glowColor = colorScheme.primarySoft,
                    showGlow = false
                )
            } else {
                val icon = when (direction) {
                    SearchPullActionDirection.Down -> Icons.Rounded.KeyboardArrowDown
                    SearchPullActionDirection.Up -> Icons.Rounded.KeyboardArrowUp
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint
            )
        }
    }
}

@Composable
internal fun SearchChrome(
    modifier: Modifier = Modifier,
    keyword: String,
    onKeywordChange: (String) -> Unit,
    placeholder: String = DefaultSearchPlaceholder,
    searchFieldReadOnly: Boolean = false,
    onSearchFieldClick: (() -> Unit)? = null,
    selectedFilter: SearchFilterOption,
    selectedOrder: SearchSortOption = SearchSortOption.Trend,
    selectedCollectedSort: SearchCollectedSortOption = SearchCollectedSortOption.ReleaseNew,
    hasSubtitle: Boolean = false,
    allAges: Boolean = false,
    selectedLocale: String,
    filterControlsLocked: Boolean,
    searchSubmitLocked: Boolean,
    showSearchSpinner: Boolean,
    showPagination: Boolean,
    page: Int,
    lastPage: Int?,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    controlsLocked: Boolean,
    chromeState: CollapsibleHeaderState,
    chromeTestTag: String = SEARCH_CHROME_TAG,
    inputTestTag: String = SEARCH_INPUT_TAG,
    clearButtonTestTag: String = SEARCH_CLEAR_BUTTON_TAG,
    submitButtonTestTag: String = SEARCH_SUBMIT_BUTTON_TAG,
    inputFocusRequester: FocusRequester? = null,
    onMeasured: (IntSize) -> Unit,
    onSearchSubmit: () -> Unit,
    onClearKeyword: (() -> Unit)? = null,
    onOptionsChanged: (SearchToolbarOptions) -> Unit,
    onGoToPage: (Int) -> Unit
) {
    val fadeOnCollapse = LocalMainHeaderPadding.current > 0.dp
    val collapseStateDescription by remember(chromeState) {
        derivedStateOf { collapsibleHeaderUiState(chromeState.collapseFraction) }
    }
    Column(
        modifier = modifier
            .onSizeChanged(onMeasured)
            // Use layout offset instead of a graphics layer so Android text selection
            // toolbars anchor to the real on-screen position of the editable field.
            .offset { IntOffset(x = 0, y = chromeState.offsetPx.roundToInt()) }
            .graphicsLayer { alpha = if (fadeOnCollapse) 1f - chromeState.collapseFraction else 1f }
            .semantics { stateDescription = collapseStateDescription }
            .testTag(chromeTestTag)
    ) {
        SearchToolbar(
            keyword = keyword,
            onKeywordChange = onKeywordChange,
            placeholder = placeholder,
            searchFieldReadOnly = searchFieldReadOnly,
            onSearchFieldClick = onSearchFieldClick,
            selectedFilter = selectedFilter,
            selectedOrder = selectedOrder,
            selectedCollectedSort = selectedCollectedSort,
            hasSubtitle = hasSubtitle,
            allAges = allAges,
            selectedLocale = selectedLocale,
            filterControlsLocked = filterControlsLocked,
            searchSubmitLocked = searchSubmitLocked,
            showSearchSpinner = showSearchSpinner,
            inputTestTag = inputTestTag,
            clearButtonTestTag = clearButtonTestTag,
            submitButtonTestTag = submitButtonTestTag,
            inputFocusRequester = inputFocusRequester,
            onSearchSubmit = onSearchSubmit,
            onClearKeyword = onClearKeyword,
            onOptionsChanged = onOptionsChanged,
        )
        if (showPagination) {
            SearchPaginationHeader(
                page = page,
                lastPage = lastPage,
                canGoPrev = canGoPrev,
                canGoNext = canGoNext,
                controlsLocked = controlsLocked,
                onGoToPage = onGoToPage
            )
        }
    }
}

internal data class SearchToolbarOptions(
    val scope: SearchFilterOption,
    val order: SearchSortOption,
    val collectedSort: SearchCollectedSortOption,
    val hasSubtitle: Boolean,
    val allAges: Boolean,
    val locale: String
)

@Composable
internal fun SearchToolbar(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    placeholder: String = DefaultSearchPlaceholder,
    searchFieldReadOnly: Boolean = false,
    onSearchFieldClick: (() -> Unit)? = null,
    selectedFilter: SearchFilterOption,
    selectedOrder: SearchSortOption = SearchSortOption.Trend,
    selectedCollectedSort: SearchCollectedSortOption = SearchCollectedSortOption.ReleaseNew,
    hasSubtitle: Boolean = false,
    allAges: Boolean = false,
    selectedLocale: String,
    filterControlsLocked: Boolean,
    searchSubmitLocked: Boolean,
    showSearchSpinner: Boolean,
    inputTestTag: String = SEARCH_INPUT_TAG,
    clearButtonTestTag: String = SEARCH_CLEAR_BUTTON_TAG,
    submitButtonTestTag: String = SEARCH_SUBMIT_BUTTON_TAG,
    inputFocusRequester: FocusRequester? = null,
    onSearchSubmit: () -> Unit,
    onClearKeyword: (() -> Unit)? = null,
    onOptionsChanged: (SearchToolbarOptions) -> Unit,
) {
    val colorScheme = AsmrTheme.colorScheme
    var filterMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val options = SearchToolbarOptions(
        scope = selectedFilter,
        order = selectedOrder,
        collectedSort = selectedCollectedSort,
        hasSubtitle = hasSubtitle,
        allAges = allAges,
        locale = selectedLocale
    )
    val supportsWorkFilters = selectedFilter.supportsWorkFilters
    val supportsSortAndLanguageOptions = selectedFilter.supportsSortAndLanguageOptions
    val activeWorkFilterCount = if (supportsWorkFilters) {
        (if (hasSubtitle && selectedFilter.supportsSubtitleFilter) 1 else 0) + (if (allAges) 1 else 0)
    } else {
        0
    }
    val dropdownContainerColor = lerp(
        colorScheme.surface,
        colorScheme.primarySoft,
        if (colorScheme.isDark) 0.16f else 0.26f
    ).copy(alpha = if (colorScheme.isDark) 0.95f else 0.97f)
        .compositeOver(colorScheme.background)

    LaunchedEffect(filterControlsLocked, searchSubmitLocked, supportsSortAndLanguageOptions) {
        if (filterControlsLocked || searchSubmitLocked || !supportsSortAndLanguageOptions) {
            filterMenuExpanded = false
            sortMenuExpanded = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SearchPageHorizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CustomSearchBar(
            value = keyword,
            onValueChange = onKeywordChange,
            placeholder = placeholder,
            modifier = Modifier.weight(1f),
            readOnly = searchFieldReadOnly,
            onFieldClick = onSearchFieldClick,
            focusRequester = inputFocusRequester,
            inputTestTag = inputTestTag,
            leadingIcon = {
                Box {
                    TextButton(
                        onClick = { filterMenuExpanded = true },
                        enabled = !filterControlsLocked,
                        modifier = Modifier
                            .height(32.dp)
                            .semantics {
                                stateDescription = when {
                                    !supportsWorkFilters -> appString(R.string.ui_the_current_scope_does_not_support_work_filtering)
                                    activeWorkFilterCount == 0 -> appString(R.string.ui_item_filtering_is_not_enabled)
                                    activeWorkFilterCount == 1 -> appString(R.string.ui_1_item_filter_enabled)
                                    else -> appString(R.string.ui_2_item_filters_enabled)
                                }
                            }
                            .testTag(SEARCH_SCOPE_BUTTON_TAG),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = colorScheme.primary,
                            disabledContentColor = colorScheme.textTertiary
                        )
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                SearchFilterIconView(
                                    icon = selectedFilter.icon,
                                    tint = if (filterControlsLocked) {
                                        colorScheme.textTertiary
                                    } else {
                                        colorScheme.primary
                                    },
                                    modifier = Modifier.size(14.dp)
                                )
                                if (activeWorkFilterCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(5.dp)
                                            .background(colorScheme.primaryStrong, CircleShape)
                                    )
                                }
                            }
                            Text(
                                text = selectedFilter.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = filterMenuExpanded,
                        onDismissRequest = { filterMenuExpanded = false },
                        modifier = Modifier.background(dropdownContainerColor)
                    ) {
                        SearchFilterOption.entries.forEachIndexed { index, option ->
                            if (index > 0) {
                                SearchMenuDivider()
                            }
                            DropdownMenuItem(
                                modifier = Modifier.testTag(
                                    "${SEARCH_SCOPE_OPTION_TAG_PREFIX}_${option.name}"
                                ),
                                text = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SearchFilterIconView(
                                            icon = option.icon,
                                            tint = if (option == selectedFilter) {
                                                colorScheme.primary
                                            } else {
                                                colorScheme.textSecondary
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = option.label,
                                            color = if (option == selectedFilter) {
                                                colorScheme.primary
                                            } else {
                                                colorScheme.textPrimary
                                            }
                                        )
                                    }
                                },
                                onClick = {
                                    filterMenuExpanded = false
                                    if (option != selectedFilter) {
                                        onOptionsChanged(
                                            options.copy(scope = option)
                                        )
                                    }
                                }
                            )
                        }

                        if (supportsWorkFilters) {
                            SearchMenuSectionLabel(appString(R.string.ui_work_screening))
                            if (selectedFilter.supportsSubtitleFilter) {
                                SearchCheckableMenuItem(
                                    label = appString(R.string.ui_with_subtitles),
                                    icon = Icons.Rounded.Subtitles,
                                    selected = hasSubtitle,
                                    testTag = SEARCH_HAS_SUBTITLE_OPTION_TAG,
                                    onClick = {
                                        onOptionsChanged(options.copy(hasSubtitle = !hasSubtitle))
                                    }
                                )
                                SearchMenuDivider()
                            }
                            SearchCheckableMenuItem(
                                label = appString(R.string.ui_all_ages),
                                icon = Icons.Rounded.FamilyRestroom,
                                selected = allAges,
                                testTag = SEARCH_ALL_AGES_OPTION_TAG,
                                onClick = {
                                    onOptionsChanged(options.copy(allAges = !allAges))
                                }
                            )
                        }

                    }
                }
            },
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (keyword.isNotBlank()) {
                        IconButton(
                            onClick = { onClearKeyword?.invoke() ?: onKeywordChange("") },
                            enabled = !searchSubmitLocked,
                            modifier = Modifier
                                .size(28.dp)
                                .testTag(clearButtonTestTag)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (supportsSortAndLanguageOptions) {
                        Box {
                            TextButton(
                                onClick = { sortMenuExpanded = true },
                                enabled = !filterControlsLocked,
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 1.dp, minHeight = 30.dp)
                                    .height(30.dp)
                                    .testTag(SEARCH_SORT_BUTTON_TAG),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = colorScheme.primary,
                                    disabledContentColor = colorScheme.textTertiary
                                )
                            ) {
                                Text(
                                    text = if (selectedFilter.isCollectedOnly) {
                                        selectedCollectedSort.label
                                    } else {
                                        selectedOrder.label
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                                modifier = Modifier.background(dropdownContainerColor)
                            ) {
                                if (selectedFilter.isCollectedOnly) {
                                    selectedFilter.collectedSortOptions.forEachIndexed { index, option ->
                                        if (index > 0) {
                                            SearchMenuDivider()
                                        }
                                        ActiveDropdownMenuItem(
                                            label = option.label,
                                            selected = option == selectedCollectedSort,
                                            testTag = "${SEARCH_COLLECTED_SORT_OPTION_TAG_PREFIX}_${option.name}",
                                            activeColor = colorScheme.primary,
                                            inactiveColor = colorScheme.textPrimary,
                                            onClick = {
                                                sortMenuExpanded = false
                                                if (option != selectedCollectedSort) {
                                                    onOptionsChanged(options.copy(collectedSort = option))
                                                }
                                            }
                                        )
                                    }
                                } else {
                                    SearchSortOption.entries.forEachIndexed { index, option ->
                                        if (index > 0) {
                                            SearchMenuDivider()
                                        }
                                        ActiveDropdownMenuItem(
                                            label = option.label,
                                            selected = option == selectedOrder,
                                            testTag = "${SEARCH_SORT_OPTION_TAG_PREFIX}_${option.name}",
                                            activeColor = colorScheme.primary,
                                            inactiveColor = colorScheme.textPrimary,
                                            onClick = {
                                                sortMenuExpanded = false
                                                if (option != selectedOrder) {
                                                    onOptionsChanged(options.copy(order = option))
                                                }
                                            }
                                        )
                                    }

                                    SearchMenuSectionLabel(appString(R.string.ui_language_of_work))
                                    SearchLocaleOptions.forEachIndexed { index, (locale, label) ->
                                        if (index > 0) {
                                            SearchMenuDivider()
                                        }
                                        ActiveDropdownMenuItem(
                                            label = label,
                                            selected = locale == selectedLocale.trim(),
                                            testTag = "${SEARCH_LANGUAGE_OPTION_TAG_PREFIX}_$locale",
                                            activeColor = colorScheme.primary,
                                            inactiveColor = colorScheme.textPrimary,
                                            onClick = {
                                                sortMenuExpanded = false
                                                if (locale != selectedLocale.trim()) {
                                                    onOptionsChanged(options.copy(locale = locale))
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    IconButton(
                        onClick = onSearchSubmit,
                        enabled = !searchSubmitLocked,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag(submitButtonTestTag)
                    ) {
                        if (showSearchSpinner) {
                            EaraLogoLoadingIndicator(
                                size = 14.dp,
                                tint = colorScheme.primary,
                                modifier = Modifier.testTag(SEARCH_SUBMIT_SPINNER_TAG)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = if (!searchSubmitLocked) {
                                    colorScheme.primary
                                } else {
                                    colorScheme.textTertiary
                                },
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = ImeAction.Search
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onSearch = { onSearchSubmit() }
            )
        )
    }
}

private val SearchLocaleOptions: List<Pair<String, String>> get() = listOf(
    "" to appString(R.string.ui_app_language),
    "en_US" to "English",
    "ja_JP" to appString(R.string.ui_japanese),
    "zh_CN" to appString(R.string.ui_simplified_chinese),
    "zh_TW" to appString(R.string.ui_traditional_chinese)
)

@Composable
private fun SearchMenuSectionLabel(label: String) {
    val colorScheme = AsmrTheme.colorScheme
    HorizontalDivider(
        modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp),
        thickness = 0.5.dp,
        color = colorScheme.textSecondary.copy(alpha = 0.24f)
    )
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = colorScheme.textSecondary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun SearchMenuDivider() {
    val colorScheme = AsmrTheme.colorScheme
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 8.dp),
        thickness = 0.5.dp,
        color = colorScheme.textSecondary.copy(alpha = 0.2f)
    )
}

@Composable
private fun SearchCheckableMenuItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val colorScheme = AsmrTheme.colorScheme
    DropdownMenuItem(
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) colorScheme.primary else colorScheme.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    color = if (selected) colorScheme.primary else colorScheme.textPrimary
                )
            }
        },
        onClick = onClick,
        modifier = Modifier
            .semantics {
                this.selected = selected
                stateDescription = if (selected) appString(R.string.ui_filtered) else appString(R.string.ui_unfiltered)
            }
            .testTag(testTag)
    )
}

@Composable
internal fun SearchPaginationHeader(
    page: Int,
    lastPage: Int?,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    controlsLocked: Boolean,
    onGoToPage: (Int) -> Unit
) {
    val colorScheme = AsmrTheme.colorScheme
    val isDark = colorScheme.isDark
    var editing by rememberSaveable(page, controlsLocked) { mutableStateOf(false) }
    val canJump = !controlsLocked && lastPage != null && lastPage > 1
    val paginationContainerColor = lerp(
        colorScheme.surface,
        colorScheme.primarySoft,
        if (isDark) 0.06f else 0.10f
    ).copy(alpha = if (isDark) 0.93f else 0.95f)
        .compositeOver(colorScheme.background)
    val paginationBorderColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        colorScheme.primaryStrong.copy(alpha = 0.14f)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SearchPageHorizontalPadding, vertical = 1.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (isDark) 10.dp else 6.dp,
                    shape = RoundedCornerShape(12.dp),
                    spotColor = if (isDark) Color.Black.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.25f),
                    ambientColor = if (isDark) Color.Black.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.25f)
                )
                .then(
                    Modifier.border(
                        width = 1.dp,
                        color = paginationBorderColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                )
                .clip(RoundedCornerShape(12.dp))
                .background(paginationContainerColor)
                .testTag(SEARCH_PAGINATION_TAG)
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .consumeTapThrough()
            )

            val rowModifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
            if (editing && canJump && lastPage != null) {
                SearchPageJumpInput(
                    page = page,
                    lastPage = lastPage,
                    onDismiss = { editing = false },
                    onGoToPage = {
                        editing = false
                        onGoToPage(it)
                    },
                    modifier = rowModifier
                )
            } else Row(
                modifier = rowModifier,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchPaginationIconButton(
                            onClick = { onGoToPage(1) },
                            enabled = canGoPrev && !controlsLocked,
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = appString(R.string.ui_return_to_first_page),
                            modifier = Modifier.testTag(SEARCH_FIRST_PAGE_BUTTON_TAG)
                        )
                        SearchPaginationIconButton(
                            onClick = { onGoToPage(page - 1) },
                            enabled = canGoPrev && !controlsLocked,
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.ui_previous_page),
                            modifier = Modifier.testTag(SEARCH_PREV_BUTTON_TAG)
                        )
                    }
                }

                Box(contentAlignment = Alignment.Center) {
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                enabled = canJump,
                                role = Role.Button,
                                onClickLabel = appString(R.string.ui_go_to_page)
                            ) { editing = true }
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = appString(R.string.ui_page_of_total, page, lastPage ?: "…"),
                            maxLines = 1,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.textPrimary
                        )
                        if (canJump) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(13.dp))
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    SearchPaginationIconButton(
                        onClick = { onGoToPage(page + 1) },
                        enabled = canGoNext && !controlsLocked,
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = appString(R.string.ui_next_page),
                        modifier = Modifier.testTag(SEARCH_NEXT_BUTTON_TAG)
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPageJumpInput(
    page: Int,
    lastPage: Int,
    onDismiss: () -> Unit,
    onGoToPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AsmrTheme.colorScheme
    var input by rememberSaveable { mutableStateOf("") }
    val target = input.toIntOrNull()?.takeIf { it != page && it in 1..lastPage }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val label = appString(R.string.ui_page_number)
    val textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.textPrimary, textAlign = TextAlign.Center)
    fun submit() {
        if (target != null) {
            keyboard?.hide()
            onGoToPage(target)
        }
    }

    fun cancel() {
        keyboard?.hide()
        onDismiss()
    }

    BackHandler(onBack = ::cancel)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        SearchPaginationIconButton(
            onClick = ::cancel,
            enabled = true,
            imageVector = Icons.Rounded.Close,
            contentDescription = appString(R.string.ui_cancel)
        )
        BasicTextField(
            value = input,
            onValueChange = { value ->
                if (value.isEmpty() || (value.all { it in '0'..'9' } && (value.toIntOrNull() ?: 0) in 1..lastPage)) {
                    input = value
                }
            },
            modifier = Modifier.weight(1f).focusRequester(focusRequester).semantics { contentDescription = label },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            decorationBox = { field ->
                Box(modifier = Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
                    if (input.isEmpty()) {
                        Text(label, style = textStyle, color = colors.textTertiary)
                    }
                    field()
                }
            }
        )
        Text("/ $lastPage", style = textStyle, color = colors.textSecondary)
        SearchPaginationIconButton(
            onClick = ::submit,
            enabled = target != null,
            imageVector = Icons.Rounded.Check,
            contentDescription = appString(R.string.ui_go_to_page)
        )
    }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
}

@Composable
private fun SearchPaginationIconButton(
    onClick: () -> Unit,
    enabled: Boolean,
    imageVector: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = AsmrTheme.colorScheme
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = if (enabled) colorScheme.primary else colorScheme.textTertiary,
            modifier = Modifier.size(17.dp)
        )
    }
}
