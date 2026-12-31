package dev.stapler.stelekit.ui.components

import dev.stapler.stelekit.ui.density.BlockMetrics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import dev.stapler.stelekit.ui.density.currentBlockMetrics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.query.QueryParser
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.domain.AhoCorasickMatcher
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.screens.FormatAction
import dev.stapler.stelekit.ui.useLongPressToSelectBlock
import dev.stapler.stelekit.ui.screens.SearchResultItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Orchestrator composable that assembles a single block row from
 * [BlockGutter], [BlockEditor] / [BlockViewer], and the autocomplete menu.
 * This is the main composition unit for a single block.
 */
/** State for a pending link-suggestion confirmation popup or context menu. */
private data class SuggestionState(
    val canonicalName: String,
    val contentStart: Int,
    val contentEnd: Int,
    val capturedContent: String,
)

private val tableUsageLogger = Logger("TableUsage")

@Composable
internal fun BlockItem(
    block: Block,
    isDebugMode: Boolean = false,
    isEditing: Boolean,
    hasChildren: Boolean = false,
    isCollapsed: Boolean = false,
    textColor: Color = Color.Unspecified,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    isSelected: Boolean = false,
    isInSelectionMode: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onEnterSelectionMode: () -> Unit = {},
    isShiftDown: Boolean = false,
    onShiftClick: () -> Unit = {},
    onStartEditing: () -> Unit,
    onStopEditing: () -> Unit,
    onContentChange: (String, Long) -> Unit,
    onLinkClick: (String) -> Unit,
    onNewBlock: (String) -> Unit,
    onSplitBlock: (String, Int) -> Unit,
    onMergeBlock: (String) -> Unit = {},
    initialCursorPosition: Int? = null,
    onBackspace: () -> Unit = {},
    onLoadContent: () -> Unit = {},
    onToggleCollapse: () -> Unit = {},
    onIndent: () -> Unit = {},
    onOutdent: () -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onFocusUp: () -> Unit = {},
    onFocusDown: () -> Unit = {},
    onResolveContent: suspend (String) -> String? = { null },
    onSearchPages: (String) -> Flow<List<SearchResultItem>> = { emptyFlow() },
    formatEvents: SharedFlow<FormatAction>? = null,
    todoToggleEvents: SharedFlow<Unit>? = null,
    suggestionMatcher: AhoCorasickMatcher? = null,
    /** Called when the user requests to navigate all suggestions on screen (via context menu). */
    onNavigateAllSuggestions: (() -> Unit)? = null,
    onSelectionChange: ((IntRange?) -> Unit)? = null,
    onDragStart: (uuid: String, rootY: Float) -> Unit = { _, _ -> },
    onDrag: (rootY: Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onLassoDragStart: (uuid: String) -> Unit = {},
    onLassoDrag: (rootY: Float) -> Unit = {},
    onLassoDragEnd: () -> Unit = {},
    dropAbove: Boolean = false,
    dropBelow: Boolean = false,
    dropAsChild: Boolean = false,
    onArchiveUrl: ((url: String, blockUuid: String) -> Unit)? = null,
    /** Called when user taps an image_annotation block thumbnail; receives the image annotation UUID. */
    onOpenAnnotationEditor: (imageAnnotationUuid: String) -> Unit = {},
    hasSectionFilter: Boolean = false,
    localPageNames: Set<String> = emptySet(),
    onUnavailableLinkTap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val metrics = currentBlockMetrics()
    val focusRequester = remember { FocusRequester() }

    var textFieldValue by remember(block.uuid) {
        mutableStateOf(TextFieldValue(text = block.content))
    }

    val textSync = remember(block.uuid) { BlockTextSync(block.content, block.version) }
    val nextVersion = { textSync.nextVersion() }
    // For text that is already in the field. Text put in the block only (an accepted suggestion) goes straight to
    // onContentChange, so that the field takes it when the block comes back.
    val sendFieldText: (String, Long) -> Unit = { text, version ->
        textSync.onSent(text)
        onContentChange(text, version)
    }
    // The cursor the manager asked for, until something is typed or tapped. Its text and its cursor are separate flows,
    // so while this holds, the text that arrives is the text the cursor was meant for.
    var askedCursor by remember(block.uuid) { mutableStateOf<Int?>(null) }

    fun showInField(value: TextFieldValue) {
        textFieldValue = value
        if (isEditing) onSelectionChange?.invoke(IntRange(value.selection.min, value.selection.max))
    }

    val takeFieldEdit = { value: TextFieldValue ->
        if (value.text != textFieldValue.text || value.selection != textFieldValue.selection) askedCursor = null
        textFieldValue = value
        onSelectionChange?.invoke(IntRange(value.selection.min, value.selection.max))
        Unit
    }

    // Autocomplete State
    var autocompleteState by remember { mutableStateOf<AutocompleteState?>(null) }
    var searchResults by remember { mutableStateOf<List<SearchResultItem>>(emptyList()) }
    var selectedIndex by remember { mutableStateOf(0) }
    var filterText by remember { mutableStateOf("") }
    var isFilterActive by remember { mutableStateOf(false) }
    var isFilterFocused by remember { mutableStateOf(false) }

    // Reset filter when autocomplete closes
    LaunchedEffect(autocompleteState) {
        if (autocompleteState == null) {
            filterText = ""
            isFilterActive = false
        }
    }

    // Derived filtered results: CreatePageItem always stays at top, rest filtered by filterText
    val filteredResults by remember {
        derivedStateOf {
            if (filterText.isBlank()) {
                searchResults
            } else {
                val ft = filterText.lowercase()
                val createItem = searchResults.firstOrNull { it is SearchResultItem.CreatePageItem }
                val filtered = searchResults
                    .filterNot { it is SearchResultItem.CreatePageItem }
                    .filter { item ->
                        when (item) {
                            is SearchResultItem.PageItem -> item.page.name.lowercase().contains(ft)
                            is SearchResultItem.AliasItem -> item.alias.lowercase().contains(ft)
                            is SearchResultItem.BlockItem -> item.block.content.lowercase().contains(ft)
                            else -> true
                        }
                    }
                if (createItem != null) listOf(createItem) + filtered else filtered
            }
        }
    }

    // Fetch autocomplete results
    LaunchedEffect(autocompleteState?.query) {
        val query = autocompleteState?.query
        if (query != null) {
            onSearchPages(query).collect { results ->
                searchResults = results
                // Default to the first real result; CreatePageItem at the top is reachable via Up
                selectedIndex = defaultAutocompleteIndex(results)
                filterText = ""
                isFilterActive = false
            }
        } else {
            searchResults = emptyList()
        }
    }

    // Text written by anything but this field: undo and redo, links, splits and merges, sync.
    LaunchedEffect(block.content, block.version) {
        if (textSync.mustAdopt(block.content, block.version, textFieldValue.text)) {
            val asked = askedCursor?.takeIf { isEditing }
            showInField(if (asked != null) TextFieldValue(block.content, TextRange(asked)) else textFieldValue.withContent(block.content))
        }
    }

    var hasFocused by remember { mutableStateOf(false) }

    // Page-suggestion popup state (null = no popup, shown on left-click)
    var suggestionState by remember { mutableStateOf<SuggestionState?>(null) }
    // Context menu state (null = closed, shown on right-click / long-press)
    var contextMenuState by remember { mutableStateOf<SuggestionState?>(null) }

    // Resolved block references content
    val resolvedRefs = remember { mutableStateMapOf<String, String>() }

    // Scan for block refs and fetch content
    LaunchedEffect(block.content) {
        MarkdownPatterns.blockRefPattern.findAll(block.content).forEach { match ->
            val refUuid = match.groupValues[1]
            if (!resolvedRefs.containsKey(refUuid)) {
                val content = onResolveContent(refUuid)
                if (content != null) {
                    resolvedRefs[refUuid] = content
                }
            }
        }
    }

    // Auto-dismiss suggestion popups when block content changes after they were captured
    LaunchedEffect(block.content) {
        if (suggestionState != null && suggestionState?.capturedContent != block.content) {
            suggestionState = null
        }
        if (contextMenuState != null && contextMenuState?.capturedContent != block.content) {
            contextMenuState = null
        }
    }

    // Request focus when entering edit mode
    LaunchedEffect(isEditing) {
        if (isEditing) {
            focusRequester.requestFocus()
        } else {
            hasFocused = false
            askedCursor = null
            autocompleteState = null // Clear autocomplete when exiting edit mode
        }
    }

    LaunchedEffect(isEditing, initialCursorPosition) {
        if (isEditing && initialCursorPosition != null) {
            askedCursor = initialCursorPosition
            showInField(textFieldValue.copy(selection = TextRange(initialCursorPosition)))
        }
    }

    // Apply formatting events from the toolbar when this block is being edited
    LaunchedEffect(isEditing, formatEvents) {
        if (isEditing && formatEvents != null) {
            formatEvents.collect { action ->
                applyFormatAction(
                    action, textFieldValue,
                    onTextFieldValueChange = takeFieldEdit,
                    onLocalVersionIncrement = nextVersion,
                    onContentChange = sendFieldText
                )
            }
        }
    }

    // GAP-005 (Story D.2.1): apply todo-toggle requests from the mobile toolbar's new overflow-row
    // "☑ TODO" button when this block is being edited — mirrors the formatEvents collector above.
    // BlockStateManager.todoToggleEvents (introduced Phase C.1) previously had no collector
    // anywhere in the UI tree, so a future toolbar/palette trigger would have been the exact
    // silently-non-functional "wired-looking but does nothing" anti-pattern this project's own
    // audit flagged for the legacy `block.toggle-todo` command.
    LaunchedEffect(isEditing, todoToggleEvents) {
        if (isEditing && todoToggleEvents != null) {
            todoToggleEvents.collect {
                val newValue = applyTodoToggle(textFieldValue)
                takeFieldEdit(newValue)
                sendFieldText(newValue.text, nextVersion())
            }
        }
    }

    // Trigger load if not loaded
    LaunchedEffect(block.isLoaded) {
        if (!block.isLoaded) {
            onLoadContent()
        }
    }

    val haptic = LocalHapticFeedback.current

    // Single source of truth for "genuine long-press on this row enters selection mode".
    // Passed down into whichever block-type composable renders the content so tap and
    // long-press are resolved by ONE gesture recognizer per row, instead of racing an
    // outer row-level detector against an inner content-level one (the root cause of
    // fast taps sometimes landing in selection mode instead of edit mode).
    // Gated per-platform by useLongPressToSelectBlock() — off on Android (the gutter's
    // detectGesturesAfterLongPress already claims long-press there) and on JVM/desktop (a
    // stationary mouse-down while positioning a text cursor is ordinary behavior, and desktop
    // has shift-click/Ctrl+A/drag-lasso as precise alternatives already).
    val onLongPressSelect: (() -> Unit)? = if (useLongPressToSelectBlock()) ({
        if (!isInSelectionMode) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onEnterSelectionMode()
        }
    }) else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                else Modifier
            )
    ) {
        // Indentation guides
        repeat(block.level) { level ->
            Box(
                modifier = Modifier
                    .padding(start = metrics.indentStep * level + metrics.indentGuideOffset)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(StelekitTheme.colors.indentGuide)
            )
        }

        // GAP-013 (Story D.3.1): DropZone.CHILD (reparent-as-child) previously rendered as only a
        // divider/indent-shift — the same visual language as ABOVE/BELOW, differing solely by a
        // 24dp indent on a thin line. That made it easy to mis-drop and silently reparent content
        // with no distinct warning. A full-row background tint gives "this will become a child of
        // the highlighted row" its own unambiguous affordance, on top of (not instead of) the
        // existing indented divider.
        val dividerColor = MaterialTheme.colorScheme.primary
        val indent = when {
            dropAsChild -> metrics.indentStep * (block.level + 1)
            dropAbove || dropBelow -> metrics.indentStep * block.level
            else -> 0.dp
        }
        Column(
            modifier = Modifier
                .then(if (dropAsChild) Modifier.background(dividerColor.copy(alpha = 0.12f)) else Modifier)
                .dropIndicator(dividerColor, indent, atTop = dropAbove, atBottom = dropBelow || dropAsChild)
        ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(
                    start = metrics.indentStep * block.level,
                    top = metrics.rowVerticalPadding,
                    bottom = metrics.rowVerticalPadding,
                ),
            verticalAlignment = Alignment.Top
        ) {
            // Gutter: drag handle, collapse toggle, bullet, debug info
            BlockGutter(
                level = block.level,
                isDebugMode = isDebugMode,
                hasChildren = hasChildren,
                isCollapsed = isCollapsed,
                onToggleCollapse = onToggleCollapse,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                isSelected = isSelected,
                isInSelectionMode = isInSelectionMode,
                onToggleSelect = onToggleSelect,
                blockUuid = block.uuid.value,
                onDragStart = onDragStart,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                onLassoDragStart = onLassoDragStart,
                onLassoDrag = onLassoDrag,
                onLassoDragEnd = onLassoDragEnd,
                metrics = metrics,
            )

            // Screen readers focus the content, so the reorder actions live there. Text rows take them
            // through [LocalBlockRowActions]; other content gets them on its root.
            val rowActions = Modifier.semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Move up") { onMoveUp(); true },
                    CustomAccessibilityAction("Move down") { onMoveDown(); true },
                    CustomAccessibilityAction("Indent") { onIndent(); true },
                    CustomAccessibilityAction("Outdent") { onOutdent(); true },
                )
            }
            val contentModifier = Modifier.weight(1f).then(rowActions)

            if (!block.isLoaded) {
                Text(
                    text = "Loading...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = metrics.textVerticalPadding)
                )
            } else if (isEditing) {
                // Edit mode
                BlockEditor(
                    textFieldValue = textFieldValue,
                    onTextFieldValueChange = takeFieldEdit,
                    focusRequester = focusRequester,
                    isEditing = isEditing,
                    hasFocused = hasFocused,
                    onHasFocusedChange = { hasFocused = it },
                    blockUuid = block.uuid.value,
                    autocompleteState = autocompleteState,
                    onAutocompleteStateChange = { autocompleteState = it },
                    searchResults = filteredResults,
                    selectedIndex = selectedIndex,
                    onSelectedIndexChange = { selectedIndex = it },
                    onEnterFilterMode = {
                        isFilterActive = true
                        // Reset to first real result index when entering filter
                        selectedIndex = defaultAutocompleteIndex(filteredResults)
                    },
                    localVersion = textSync.version,
                    onLocalVersionIncrement = nextVersion,
                    onContentChange = sendFieldText,
                    currentValue = { textFieldValue },
                    onStopEditing = { if (!isFilterFocused) onStopEditing() },
                    onNewBlock = onNewBlock,
                    onSplitBlock = onSplitBlock,
                    onMergeBlock = onMergeBlock,
                    onBackspace = onBackspace,
                    onIndent = onIndent,
                    onOutdent = onOutdent,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                    onFocusUp = onFocusUp,
                    onFocusDown = onFocusDown,
                    modifier = contentModifier,
                    textStyle = if (block.blockType is BlockType.Heading) {
                        headingTextStyle(headingLevelFromContent(block.content))
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    contentPadding = editorPadding(block.blockType, metrics),
                )
            } else {
                // View mode — dispatch on block type
                // Flag-gated (short-circuits when both are off): Logseq-indented tables parse as Bullet (ADR-010).
                val tablePrefs = LocalTablePreferences.current.prefs
                val tableAwareBlockType = remember(block.content, block.blockType, tablePrefs.inlineEditEnabled, tablePrefs.sheetEnabled) {
                    if (tablePrefs.bulletMayBeTable(block)) BlockType.Table else block.blockType
                }
                val queryContext = LocalQueryBlockContext.current
                // Content-based (not blockType-based) so a freshly typed query block goes live
                // without a reload; whole-block-only, so inline mixes keep the literal rendering.
                val liveQueryArg = remember(block.content, queryContext.enabled, queryContext.executor) {
                    if (!queryContext.enabled || queryContext.executor == null) null
                    else queryArgFromContent(block.content)?.takeIf {
                        val err = QueryParser.parse(it).leftOrNull()
                        err == null || err is DomainError.ParseError.UnsupportedForm
                    }
                }
                if (liveQueryArg != null) QueryBlock(
                    rawQuery = liveQueryArg,
                    queryExecutor = queryContext.executor,
                    pageRepository = queryContext.pageRepository,
                    onStartEditing = onStartEditing,
                    onLinkClick = onLinkClick,
                    modifier = contentModifier,
                ) else when (tableAwareBlockType) {
                    is BlockType.ImageAnnotation -> ImageAnnotationBlockItem(
                        block = block,
                        onOpenAnnotationEditor = onOpenAnnotationEditor,
                        onStartEditing = onStartEditing,
                        isInSelectionMode = isInSelectionMode,
                        onToggleSelect = onToggleSelect,
                        onLongPressSelect = onLongPressSelect,
                        modifier = contentModifier,
                    )
                    is BlockType.Heading -> CompositionLocalProvider(LocalBlockRowActions provides rowActions) {
                        HeadingBlock(
                            content = block.content,
                            level = headingLevelFromContent(block.content),
                            linkColor = linkColor,
                            onStartEditing = onStartEditing,
                            onLinkClick = onLinkClick,
                            isInSelectionMode = isInSelectionMode,
                            onToggleSelect = onToggleSelect,
                            onLongPressSelect = onLongPressSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    is BlockType.ThematicBreak -> ThematicBreakBlock(
                        onStartEditing = onStartEditing,
                        isInSelectionMode = isInSelectionMode,
                        onToggleSelect = onToggleSelect,
                        onLongPressSelect = onLongPressSelect,
                        modifier = contentModifier,
                    )
                    is BlockType.CodeFence -> {
                        val language = codeFenceLanguage(block.content)
                        if (language.equals("mermaid", ignoreCase = true)) {
                            MermaidBlock(
                                content = block.content,
                                onStartEditing = onStartEditing,
                                isInSelectionMode = isInSelectionMode,
                                onToggleSelect = onToggleSelect,
                                onLongPressSelect = onLongPressSelect,
                                modifier = contentModifier,
                                contentVerticalPadding = metrics.cardVerticalPadding,
                                fallback = { fallbackContent, fallbackModifier ->
                                    CodeFenceBlock(
                                        content = fallbackContent,
                                        language = "mermaid",
                                        onStartEditing = onStartEditing,
                                        modifier = fallbackModifier,
                                        isInSelectionMode = isInSelectionMode,
                                        onToggleSelect = onToggleSelect,
                                        onLongPressSelect = onLongPressSelect,
                                    )
                                },
                            )
                        } else {
                            CodeFenceBlock(
                                content = block.content,
                                language = language,
                                onStartEditing = onStartEditing,
                                isInSelectionMode = isInSelectionMode,
                                onToggleSelect = onToggleSelect,
                                onLongPressSelect = onLongPressSelect,
                                modifier = contentModifier,
                            )
                        }
                    }
                    is BlockType.Blockquote -> CompositionLocalProvider(LocalBlockRowActions provides rowActions) {
                        BlockquoteBlock(
                            content = block.content,
                            linkColor = linkColor,
                            onStartEditing = onStartEditing,
                            onLinkClick = onLinkClick,
                            isInSelectionMode = isInSelectionMode,
                            onToggleSelect = onToggleSelect,
                            onLongPressSelect = onLongPressSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    is BlockType.OrderedListItem -> CompositionLocalProvider(LocalBlockRowActions provides rowActions) {
                        OrderedListItemBlock(
                            content = block.content,
                            number = orderedListNumber(block.content),
                            linkColor = linkColor,
                            onStartEditing = onStartEditing,
                            onLinkClick = onLinkClick,
                            isInSelectionMode = isInSelectionMode,
                            onToggleSelect = onToggleSelect,
                            onLongPressSelect = onLongPressSelect,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    is BlockType.Table -> {
                        val tableCommit = LocalTableCommitAction.current
                        val openSheet = LocalOpenTableSheetAction.current
                        val tableFlagsOn = tablePrefs.inlineEditEnabled || tablePrefs.sheetEnabled
                        TableBlock(
                            content = block.content,
                            onStartEditing = if (tableFlagsOn) {
                                {
                                    tableUsageLogger.info("via=raw")
                                    onStartEditing()
                                }
                            } else onStartEditing,
                            blockUuid = block.uuid,
                            onCommit = { s ->
                                if (tableCommit != null) tableCommit(block.uuid, s, textSync.version)
                                else onContentChange(s, maxOf(nextVersion(), block.version + 1))
                            },
                            onOpenSheet = openSheet?.let { open -> { open(block.uuid) } },
                            inBlockSelectionMode = isInSelectionMode,
                            linkColor = linkColor,
                            onLinkClick = onLinkClick,
                            isInSelectionMode = isInSelectionMode,
                            onToggleSelect = onToggleSelect,
                            onLongPressSelect = onLongPressSelect,
                            modifier = contentModifier,
                        )
                    }
                    is BlockType.RawHtml -> CodeFenceBlock(
                        // Rendered like a code fence (monospace, no inline-markdown parsing)
                        // per RawHtmlBlockNode's KDoc — raw HTML is passed through verbatim
                        // and should not be interpreted as Markdown.
                        content = block.content,
                        language = "html",
                        onStartEditing = onStartEditing,
                        isInSelectionMode = isInSelectionMode,
                        onToggleSelect = onToggleSelect,
                        onLongPressSelect = onLongPressSelect,
                        modifier = contentModifier,
                    )
                    else -> {
                        val imageData = remember(block.content) { extractSingleImageNode(block.content) }
                        if (imageData != null) {
                            val (url, altText) = imageData
                            val annotateImage = LocalAnnotateImageAction.current
                            val sketchSlug = remember(url) { dev.stapler.stelekit.sketch.SketchEmbed.slugOf(url) }
                            val openSketch = LocalOpenSketchAction.current
                            ImageBlock(
                                url = url,
                                altText = altText,
                                onStartEditing = onStartEditing,
                                onAnnotate = if (sketchSlug != null) null else annotateImage?.let { action -> { action(url, block) } },
                                onOpenSketch = if (sketchSlug != null && openSketch != null) ({ openSketch(sketchSlug) }) else null,
                                sketchSlug = sketchSlug,
                                onRemoveSketchEmbed = if (sketchSlug != null) ({ onContentChange("", nextVersion()) }) else null,
                                isInSelectionMode = isInSelectionMode,
                                onToggleSelect = onToggleSelect,
                                onLongPressSelect = onLongPressSelect,
                                modifier = contentModifier,
                            )
                        } else {
                            CompositionLocalProvider(LocalBlockRowActions provides rowActions) {
                                BlockViewer( // BULLET, PARAGRAPH, unknown
                                    content = block.content,
                                    textColor = textColor,
                                    linkColor = linkColor,
                                    resolvedRefs = resolvedRefs,
                                    onLinkClick = onLinkClick,
                                    onStartEditing = onStartEditing,
                                    modifier = Modifier.weight(1f),
                                    isShiftDown = isShiftDown,
                                    onShiftClick = onShiftClick,
                                    isInSelectionMode = isInSelectionMode,
                                    onToggleSelect = onToggleSelect,
                                    onLongPressSelect = onLongPressSelect,
                                    suggestionMatcher = suggestionMatcher,
                                    onSuggestionClick = { canonicalName, contentStart, contentEnd ->
                                        suggestionState = SuggestionState(canonicalName, contentStart, contentEnd, block.content)
                                    },
                                    onSuggestionRightClick = { canonicalName, contentStart, contentEnd ->
                                        contextMenuState = SuggestionState(canonicalName, contentStart, contentEnd, block.content)
                                    },
                                    onUrlRightClick = onArchiveUrl?.let { archive -> { url -> archive(url, block.uuid.value) } },
                                    hasSectionFilter = hasSectionFilter,
                                    localPageNames = localPageNames,
                                    onUnavailableLinkTap = onUnavailableLinkTap,
                                )
                            }
                        }
                    }
                }
            }
        }
        } // end Column

        // Render page-suggestion confirmation popup (left-click)
        val pending = suggestionState
        if (pending != null) {
            LinkSuggestionPopup(
                canonicalPageName = pending.canonicalName,
                onConfirm = {
                    if (pending.capturedContent != block.content) {
                        // Block was edited since the suggestion was captured — dismiss without linking
                        suggestionState = null
                    } else {
                        // Positional replacement — avoids replaceFirst ambiguity when the
                        // matched text appears more than once in the block content.
                        val content = block.content
                        val safeEnd = pending.contentEnd.coerceAtMost(content.length)
                        val safeStart = pending.contentStart.coerceIn(0, safeEnd)
                        val newContent = content.substring(0, safeStart) +
                            "[[${pending.canonicalName}]]" +
                            content.substring(safeEnd)
                        onContentChange(newContent, nextVersion())
                        suggestionState = null
                    }
                },
                onDismiss = { suggestionState = null },
            )
        }

        // Render suggestion context menu (right-click / long-press)
        val ctxMenu = contextMenuState
        if (ctxMenu != null) {
            SuggestionContextMenu(
                canonicalName = ctxMenu.canonicalName,
                expanded = true,
                onDismiss = { contextMenuState = null },
                onLink = {
                    if (ctxMenu.capturedContent != block.content) {
                        // Block was edited since the suggestion was captured — dismiss without linking
                        contextMenuState = null
                    } else {
                        val content = block.content
                        val safeEnd = ctxMenu.contentEnd.coerceAtMost(content.length)
                        val safeStart = ctxMenu.contentStart.coerceIn(0, safeEnd)
                        val newContent = content.substring(0, safeStart) +
                            "[[${ctxMenu.canonicalName}]]" +
                            content.substring(safeEnd)
                        onContentChange(newContent, nextVersion())
                        contextMenuState = null
                    }
                },
                onSkip = { contextMenuState = null },
                onNavigateAll = {
                    contextMenuState = null
                    onNavigateAllSuggestions?.invoke()
                },
            )
        }

        // Render Autocomplete Menu
        val capturedAutocompleteState = autocompleteState
        if (capturedAutocompleteState != null && searchResults.isNotEmpty()) {
            AutocompleteMenu(
                items = filteredResults,
                selectedIndex = selectedIndex,
                onItemSelected = { item ->
                    applyAutocompleteSelection(
                        searchResults = filteredResults,
                        selectedIndex = filteredResults.indexOf(item).coerceAtLeast(0),
                        textFieldValue = textFieldValue,
                        onTextFieldValueChange = takeFieldEdit,
                        autocompleteState = capturedAutocompleteState,
                        onAutocompleteStateChange = { autocompleteState = it },
                        onLocalVersionIncrement = nextVersion,
                        onContentChange = sendFieldText,
                    )
                },
                onDismiss = { autocompleteState = null },
                cursorRect = autocompleteState?.cursorRect,
                filterText = filterText,
                isFilterActive = isFilterActive,
                onFilterTextChange = { newFilter ->
                    filterText = newFilter
                    // Reset selection to first real result when filter changes
                    selectedIndex = defaultAutocompleteIndex(filteredResults)
                },
                onFilterFocusChange = { focused -> isFilterFocused = focused },
                onDeactivateFilter = {
                    isFilterActive = false
                    filterText = ""
                    try { focusRequester.requestFocus() } catch (_: IllegalStateException) {}
                }
            )
        }
    }
}

/** A 2dp line along the row's top or bottom edge, starting [indent] in from the start side. */
private fun Modifier.dropIndicator(color: Color, indent: Dp, atTop: Boolean, atBottom: Boolean): Modifier =
    if (!atTop && !atBottom) this else drawWithContent {
        drawContent()
        val thickness = 2.dp.toPx()
        val start = indent.toPx()
        val left = if (layoutDirection == LayoutDirection.Ltr) start else 0f
        val line = Size(size.width - start, thickness)
        if (atTop) drawRect(color, topLeft = Offset(left, 0f), size = line)
        if (atBottom) drawRect(color, topLeft = Offset(left, size.height - thickness), size = line)
    }

/** Where the viewer of each block type puts its text; the raw-text editor starts in the same place. */
internal fun editorPadding(type: BlockType, metrics: BlockMetrics): PaddingValues = when (type) {
    is BlockType.Heading -> PaddingValues(top = metrics.headingTopPadding, bottom = metrics.headingBottomPadding)
    // Accent bar and gap on the left; the quote's padding plus its text's.
    BlockType.Blockquote -> PaddingValues(
        start = 11.dp,
        top = metrics.quoteVerticalPadding + metrics.textVerticalPadding,
        bottom = metrics.quoteVerticalPadding + metrics.textVerticalPadding,
    )
    is BlockType.CodeFence -> PaddingValues(horizontal = 12.dp, vertical = metrics.cardVerticalPadding)
    else -> PaddingValues(vertical = metrics.textVerticalPadding)
}

/** Counts leading `#` characters in [content] to determine heading level (1–6). */
private fun headingLevelFromContent(content: String): Int {
    var count = 0
    for (c in content) {
        if (c == '#') count++ else break
    }
    return count.coerceIn(1, 6)
}

/** Extracts the language identifier from the first line of a fenced code block. */
private fun codeFenceLanguage(content: String): String {
    val firstLine = content.lines().firstOrNull() ?: return ""
    return firstLine.trimStart('`', '~').trim()
}

/** Parses the numeric prefix from an ordered list item (e.g. `"3. text"` → `3`). */
private fun orderedListNumber(content: String): Int {
    return content.trimStart().takeWhile { it.isDigit() }.toIntOrNull() ?: 1
}
