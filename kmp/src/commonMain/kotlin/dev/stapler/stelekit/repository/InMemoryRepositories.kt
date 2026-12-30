@file:Suppress("InMemoryPagination") // in-memory test fake — drop/take IS the right implementation
package dev.stapler.stelekit.repository

import dev.stapler.stelekit.merge.SelectionFilter
import dev.stapler.stelekit.merge.filteredAndSorted
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.util.FractionalIndexing
import dev.stapler.stelekit.model.BlockPropertyKeys
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.model.Property
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import arrow.core.Either
import arrow.core.right
import arrow.core.left
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.util.ContentHasher

/**
 * In-memory implementation of BlockRepository for testing purposes.
 * Updated to use UUID-native storage.
 */
@OptIn(DirectRepositoryWrite::class)
class InMemoryBlockRepository : BlockRepository {

    private val blocks = MutableStateFlow<Map<String, Block>>(emptyMap())

    override fun getBlockByUuid(uuid: BlockUuid): Flow<Either<DomainError, Block?>> {
        return blocks.map { map ->
            map[uuid.value].right()
        }
    }

    override fun getBlockChildren(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> {
        return blocks.map { map ->
            map.values.filter { it.parentUuid == blockUuid }.sortedBy { it.position }.right()
        }
    }

    override fun getBlockHierarchy(rootUuid: BlockUuid): Flow<Either<DomainError, List<BlockWithDepth>>> {
        return blocks.map { map ->
            val result = mutableListOf<BlockWithDepth>()
            collectHierarchy(map, rootUuid.value, 0, result)
            result.right()
        }
    }

    private fun collectHierarchy(
        allBlocks: Map<String, Block>,
        uuid: String,
        depth: Int,
        result: MutableList<BlockWithDepth>
    ) {
        val block = allBlocks[uuid] ?: return
        result.add(BlockWithDepth(block, depth))
        val children = allBlocks.values.filter { it.parentUuid == block.uuid }.sortedBy { it.position }
        children.forEach { child ->
            collectHierarchy(allBlocks, child.uuid.value, depth + 1, result)
        }
    }

    override fun getBlockAncestors(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> {
        return blocks.map { map ->
            val ancestors = mutableListOf<Block>()
            var currentUuid: String? = blockUuid.value
            while (currentUuid != null) {
                val block = map[currentUuid] ?: break
                if (block.parentUuid != null) {
                    val parent = map[block.parentUuid?.value]
                    if (parent != null) {
                        ancestors.add(parent)
                        currentUuid = parent.uuid.value
                    } else {
                        break
                    }
                } else {
                    break
                }
            }
            ancestors.reversed().right()
        }
    }

    override fun getBlockParent(blockUuid: BlockUuid): Flow<Either<DomainError, Block?>> {
        return blocks.map { map ->
            val block = map[blockUuid.value] ?: return@map null.right()
            val parent = block.parentUuid?.let { map[it.value] }
            parent.right()
        }
    }

    override fun getBlockSiblings(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> {
        return blocks.map { map ->
            val block = map[blockUuid.value] ?: return@map emptyList<Block>().right()
            val siblings = if (block.parentUuid != null) {
                map.values.filter { it.parentUuid == block.parentUuid && it.uuid.value != blockUuid.value }
            } else {
                map.values.filter { it.parentUuid == null && it.uuid.value != blockUuid.value && it.pageUuid == block.pageUuid }
            }
            siblings.sortedBy { it.position }.right()
        }
    }

    override suspend fun countAllBlocks(): Either<DomainError, Long> = blocks.value.size.toLong().right()

    override suspend fun countBlocksForPages(pageUuids: Collection<PageUuid>): Either<DomainError, Map<PageUuid, Int>> {
        val wanted = pageUuids.toSet()
        return blocks.value.values.filter { it.pageUuid in wanted }.groupingBy { it.pageUuid }.eachCount().right()
    }

    override fun getBlocksForPage(pageUuid: PageUuid): Flow<Either<DomainError, List<Block>>> {
        return blocks.map { map ->
            val pageBlocks = map.values.filter { it.pageUuid == pageUuid }.sortedBy { it.position }
            pageBlocks.right()
        }
    }

    override suspend fun getBlocksByUuids(uuids: List<BlockUuid>): Either<DomainError, List<Block>> {
        val uuidSet = uuids.map { it.value }.toHashSet()
        return blocks.value.values.filter { it.uuid.value in uuidSet }.right()
    }

    override suspend fun deleteBlocksForPage(pageUuid: PageUuid): Either<DomainError, Unit> {
        val current = this.blocks.value.toMutableMap()
        val toRemove = current.values.filter { it.pageUuid == pageUuid }.map { it.uuid.value }
        toRemove.forEach { current.remove(it) }
        this.blocks.value = current
        return Unit.right()
    }

    override suspend fun deleteBlocksForPages(pageUuids: List<PageUuid>): Either<DomainError, Unit> {
        if (pageUuids.isEmpty()) return Unit.right()
        val uuidSet = pageUuids.toSet()
        val current = this.blocks.value.toMutableMap()
        val toRemove = current.values.filter { it.pageUuid in uuidSet }.map { it.uuid.value }
        toRemove.forEach { current.remove(it) }
        this.blocks.value = current
        return Unit.right()
    }

    override suspend fun clear(): Either<DomainError, Unit> {
        blocks.value = emptyMap()
        return Unit.right()
    }

    override suspend fun saveBlocks(blocks: List<Block>): Either<DomainError, Unit> {
        val current = this.blocks.value.toMutableMap()
        blocks.forEach { current[it.uuid.value] = it }
        this.blocks.value = current
        return Unit.right()
    }

    override suspend fun saveBlocksUpdate(blocks: List<Block>): Either<DomainError, Unit> =
        saveBlocks(blocks)

    override suspend fun saveBlock(block: Block): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        current[block.uuid.value] = block
        blocks.value = current
        return Unit.right()
    }

    override suspend fun updateBlockContentOnly(blockUuid: BlockUuid, content: String): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val existing = current[blockUuid.value] ?: return Unit.right()
        current[blockUuid.value] = existing.copy(content = content, version = existing.version + 1, updatedAt = kotlin.time.Clock.System.now())
        blocks.value = current
        return Unit.right()
    }

    override suspend fun updateBlockContentsForRename(
        updates: List<Pair<BlockUuid, String>>,
        oldPageName: String,
        newPageName: String,
    ): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val now = kotlin.time.Clock.System.now()
        for ((uuid, content) in updates) {
            val existing = current[uuid.value] ?: continue
            current[uuid.value] = existing.copy(content = content, version = existing.version + 1, updatedAt = now)
        }
        blocks.value = current
        return Unit.right()
    }

    override suspend fun updateBlockPropertiesOnly(blockUuid: BlockUuid, properties: Map<String, String>): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val existing = current[blockUuid.value] ?: return Unit.right()
        current[blockUuid.value] = existing.copy(properties = properties)
        blocks.value = current
        return Unit.right()
    }

    override suspend fun deleteBlock(blockUuid: BlockUuid, deleteChildren: Boolean): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()

        if (deleteChildren) {
            val uuidsToDelete = mutableListOf(blockUuid.value)
            var index = 0
            while (index < uuidsToDelete.size) {
                val currentUuid = uuidsToDelete[index]
                val childBlocks = current.values.filter { it.parentUuid?.value == currentUuid }
                childBlocks.forEach { child ->
                    uuidsToDelete.add(child.uuid.value)
                }
                index++
            }
            uuidsToDelete.forEach { current.remove(it) }
            // Repair sibling chain: fix positions of remaining siblings after deletion
            repairSiblingPositions(current, block.pageUuid.value, block.parentUuid)
        } else {
            // Orphan children - they become root blocks (parent = null, level = 0)
            val children = current.values.filter { it.parentUuid == blockUuid }
            for (child in children) {
                val levelDelta = 0 - child.level
                val updatedChild = child.copy(parentUuid = null, level = 0)
                current[child.uuid.value] = updatedChild

                // Recursively adjust levels for descendants
                adjustDescendantLevels(child.uuid.value, levelDelta, current)
            }
            current.remove(blockUuid.value)
            // Repair sibling chain: fix positions of remaining siblings after deletion
            repairSiblingPositions(current, block.pageUuid.value, block.parentUuid)
        }
        blocks.value = current
        return Unit.right()
    }

    override suspend fun deleteBulk(blockUuids: List<BlockUuid>, deleteChildren: Boolean): Either<DomainError, Unit> {
        blockUuids.forEach { uuid ->
            deleteBlock(uuid, deleteChildren)
        }
        return Unit.right()
    }

    private fun repairSiblingPositions(
        current: MutableMap<String, Block>,
        pageUuid: String,
        parentUuid: BlockUuid?
    ) {
        val siblings = current.values
            .filter { it.pageUuid.value == pageUuid && it.parentUuid == parentUuid }
            .sortedBy { it.position }

        var prevPosition: String? = null
        for (sibling in siblings) {
            val expectedPosition = FractionalIndexing.generateKeyBetween(prevPosition, null)
            if (sibling.position != expectedPosition) {
                current[sibling.uuid.value] = sibling.copy(position = expectedPosition)
            }
            prevPosition = expectedPosition
        }
    }

    override suspend fun moveBlock(
        blockUuid: BlockUuid,
        newParentUuid: BlockUuid?,
        newPosition: String
    ): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()
        if (wouldCreateCycle(blockUuid, newParentUuid) { current[it.value]?.parentUuid }) return MOVE_CYCLE_ERROR.left()

        val newLevel = if (newParentUuid == null) 0 else (current[newParentUuid.value]?.level ?: -1) + 1
        val levelDelta = newLevel - block.level

        val updatedBlock = block.copy(
            parentUuid = newParentUuid,
            position = newPosition,
            level = newLevel
        )
        current[blockUuid.value] = updatedBlock

        if (levelDelta != 0) {
            adjustDescendantLevels(block.uuid.value, levelDelta, current)
        }

        blocks.value = current
        return Unit.right()
    }

    override suspend fun indentBlock(blockUuid: BlockUuid): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()

        val siblings = current.values
            .filter { it.pageUuid == block.pageUuid && it.parentUuid == block.parentUuid }
            .sortedBy { it.position }

        val blockIndex = siblings.indexOfFirst { it.uuid.value == blockUuid.value }
        if (blockIndex <= 0) return Unit.right() // No previous sibling

        val prevSibling = siblings[blockIndex - 1]
        val prevSiblingChildren = current.values.filter { it.parentUuid == prevSibling.uuid }
        val lastPrevSiblingChild = prevSiblingChildren.maxByOrNull { it.position }
        val newPosition = FractionalIndexing.generateKeyBetween(lastPrevSiblingChild?.position, null)

        val updatedBlock = block.copy(parentUuid = prevSibling.uuid, level = block.level + 1, position = newPosition)
        current[block.uuid.value] = updatedBlock

        adjustDescendantLevels(block.uuid.value, +1, current)

        blocks.value = current
        return Unit.right()
    }

    override suspend fun outdentBlock(blockUuid: BlockUuid): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()
        val parentUuid = block.parentUuid ?: return Unit.right() // Already at root

        val parent = current[parentUuid.value] ?: return Unit.right()
        val grandParentUuid = parent.parentUuid

        val grandparentChildren = current.values
            .filter { it.pageUuid == block.pageUuid && it.parentUuid == grandParentUuid }
            .sortedBy { it.position }

        val parentInGrandchildren = grandparentChildren.find { it.uuid == parentUuid }
        val nextOfParent = grandparentChildren.firstOrNull {
            it.uuid != parentUuid && it.position > (parentInGrandchildren?.position ?: "")
        }
        val newPosition = FractionalIndexing.generateKeyBetween(parentInGrandchildren?.position, nextOfParent?.position)

        val updatedBlock = block.copy(parentUuid = grandParentUuid, level = parent.level, position = newPosition)
        current[block.uuid.value] = updatedBlock

        val levelDelta = parent.level - block.level
        if (levelDelta != 0) {
            adjustDescendantLevels(block.uuid.value, levelDelta, current)
        }

        blocks.value = current
        return Unit.right()
    }

    override suspend fun moveBlockUp(blockUuid: BlockUuid): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()

        val siblings = current.values
            .filter { it.pageUuid == block.pageUuid && it.parentUuid == block.parentUuid }
            .sortedBy { it.position }

        val blockIndex = siblings.indexOfFirst { it.uuid.value == blockUuid.value }
        if (blockIndex <= 0) return Unit.right()

        val prevSibling = siblings[blockIndex - 1]
        current[block.uuid.value] = block.copy(position = prevSibling.position)
        current[prevSibling.uuid.value] = prevSibling.copy(position = block.position)

        blocks.value = current
        return Unit.right()
    }

    override suspend fun moveBlockDown(blockUuid: BlockUuid): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return Unit.right()

        val siblings = current.values
            .filter { it.pageUuid == block.pageUuid && it.parentUuid == block.parentUuid }
            .sortedBy { it.position }

        val blockIndex = siblings.indexOfFirst { it.uuid.value == blockUuid.value }
        if (blockIndex < 0 || blockIndex >= siblings.size - 1) return Unit.right()

        val nextSibling = siblings[blockIndex + 1]
        current[block.uuid.value] = block.copy(position = nextSibling.position)
        current[nextSibling.uuid.value] = nextSibling.copy(position = block.position)

        blocks.value = current
        return Unit.right()
    }

    override suspend fun mergeBlocks(blockUuid: BlockUuid, nextBlockUuid: BlockUuid, separator: String): Either<DomainError, Unit> {
        val current = blocks.value.toMutableMap()
        val blockA = current[blockUuid.value] ?: return Unit.right()
        val blockB = current[nextBlockUuid.value] ?: return Unit.right()

        // 1. Update content of block A
        current[blockUuid.value] = blockA.copy(content = blockA.content + separator + blockB.content)

        // 2. Reparent children of block B to block A
        val childrenOfB = current.values.filter { it.parentUuid == blockB.uuid }.sortedBy { it.position }
        val lastChildOfA = current.values.filter { it.parentUuid == blockA.uuid }.maxByOrNull { it.position }
        var nextPrevPosition: String? = lastChildOfA?.position

        val targetLevelForChildren = blockA.level + 1

        for (child in childrenOfB) {
            val levelDelta = targetLevelForChildren - child.level
            val nextChildPosition = FractionalIndexing.generateKeyBetween(nextPrevPosition, null)
            nextPrevPosition = nextChildPosition
            val updatedChild = child.copy(
                parentUuid = blockA.uuid,
                position = nextChildPosition,
                level = targetLevelForChildren
            )
            current[child.uuid.value] = updatedChild
            // Recursively adjust levels for this child's descendants
            if (levelDelta != 0) {
                adjustDescendantLevels(child.uuid.value, levelDelta, current)
            }
        }

        // 3. Remove block B
        current.remove(nextBlockUuid.value)

        // Repair sibling positions after deletion
        repairSiblingPositions(current, blockA.pageUuid.value, blockA.parentUuid)

        blocks.value = current
        return Unit.right()
    }

    override suspend fun splitBlock(
        blockUuid: BlockUuid,
        cursorPosition: Int,
        newBlockUuid: BlockUuid?,
    ): Either<DomainError, Block> {
        val current = blocks.value.toMutableMap()
        val block = current[blockUuid.value] ?: return DomainError.DatabaseError.WriteFailed("Block not found").left()

        val firstPart = block.content.substring(0, cursorPosition).trim()
        val secondPart = block.content.substring(cursorPosition).trim()

        val updatedBlock = block.copy(content = firstPart)
        val nextSiblingPosition = current.values
            .filter { it.pageUuid == block.pageUuid && it.parentUuid == block.parentUuid }
            .sortedBy { it.position }
            .firstOrNull { it.position > block.position }
            ?.position
        val newPosition = FractionalIndexing.generateKeyBetween(block.position, nextSiblingPosition)

        val newBlock = block.copy(
            uuid = newBlockUuid ?: BlockUuid(dev.stapler.stelekit.util.UuidGenerator.generateV7()),
            content = secondPart,
            position = newPosition,
            level = block.level
        )

        current[blockUuid.value] = updatedBlock
        current[newBlock.uuid.value] = newBlock
        blocks.value = current
        return newBlock.right()
    }

    private fun adjustDescendantLevels(
        parentUuid: String,
        delta: Int,
        current: MutableMap<String, Block>,
        visited: MutableSet<String> = mutableSetOf()
    ) {
        if (parentUuid in visited) return
        visited.add(parentUuid)

        val children = current.values.filter { it.parentUuid?.value == parentUuid }
        for (child in children) {
            val newLevel = child.level + delta
            if (newLevel >= 0) {
                current[child.uuid.value] = child.copy(level = newLevel)
                adjustDescendantLevels(child.uuid.value, delta, current, visited)
            }
        }
    }

    override fun getLinkedReferences(pageName: String): Flow<Either<DomainError, List<Block>>> {
        // Matches [[name]] and [[name|alias]] forms
        val patterns = compileLinkPatterns(pageName)
        return blocks.map { map ->
            val linkedBlocks = map.values.filter { block ->
                isLinkedReference(block.content, patterns)
            }
            linkedBlocks.sortedBy { it.pageUuid.value }.right()
        }
    }

    override fun getLinkedReferences(pageName: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Block>>> {
        // Matches [[name]] and [[name|alias]] forms
        val patterns = compileLinkPatterns(pageName)
        return blocks.map { map ->
            val linkedBlocks = map.values.filter { block ->
                isLinkedReference(block.content, patterns)
            }
            linkedBlocks.sortedBy { it.pageUuid.value }.drop(offset).take(limit).right()
        }
    }

    override fun getUnlinkedReferences(pageName: String): Flow<Either<DomainError, List<Block>>> {
        // Matches [[name]] and [[name|alias]] forms
        val wikiLinkPattern = "\\[\\[${Regex.escape(pageName)}(\\|[^\\]]*)?\\]\\]".toRegex(RegexOption.IGNORE_CASE)
        val plainTextPattern = "\\b${Regex.escape(pageName)}\\b".toRegex(RegexOption.IGNORE_CASE)
        return blocks.map { map ->
            val unlinkedBlocks = map.values.filter { block ->
                dev.stapler.stelekit.domain.LinkProtectedSpans.containsOutsideUrls(plainTextPattern, block.content) &&
                    !wikiLinkPattern.containsMatchIn(block.content)
            }
            unlinkedBlocks.sortedBy { it.pageUuid.value }.right()
        }
    }

    override fun getUnlinkedReferences(pageName: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Block>>> {
        // Matches [[name]] and [[name|alias]] forms
        val wikiLinkPattern = "\\[\\[${Regex.escape(pageName)}(\\|[^\\]]*)?\\]\\]".toRegex(RegexOption.IGNORE_CASE)
        val plainTextPattern = "\\b${Regex.escape(pageName)}\\b".toRegex(RegexOption.IGNORE_CASE)
        return blocks.map { map ->
            val unlinkedBlocks = map.values.filter { block ->
                dev.stapler.stelekit.domain.LinkProtectedSpans.containsOutsideUrls(plainTextPattern, block.content) &&
                    !wikiLinkPattern.containsMatchIn(block.content)
            }
            unlinkedBlocks.sortedBy { it.pageUuid.value }.drop(offset).take(limit).right()
        }
    }

    override fun searchBlocksByContent(query: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Block>>> {
        return blocks.map { map ->
            val matchingBlocks = map.values.filter { block ->
                block.content.contains(query, ignoreCase = true)
            }
            matchingBlocks.sortedBy { it.pageUuid.value }.drop(offset).take(limit).right()
        }
    }

    override fun findBlocksWithTaskMarker(
        markers: Set<String>,
        limit: Int,
        offset: Int,
    ): Flow<Either<DomainError, List<Block>>> = blocks.map { map ->
        map.values
            .filter { b -> markers.any { m -> b.content == m || b.content.startsWith("$m ") } }
            .sortedByDescending { it.createdAt }
            .drop(offset)
            .take(limit)
            .right()
    }

    override fun findReferencingBlocksReactive(
        pageName: String,
        limit: Int,
        offset: Int,
    ): Flow<Either<DomainError, List<Block>>> {
        val patterns = compileLinkPatterns(pageName)
        return blocks.map { map ->
            map.values
                .filter { isLinkedReference(it.content, patterns) }
                .sortedBy { it.pageUuid.value }
                .drop(offset)
                .take(limit)
                .right()
        }
    }

    override fun countLinkedReferences(pageName: String): Flow<Either<DomainError, Long>> =
        flowOf(0L.right())

    override fun findDuplicateBlocks(limit: Int): Flow<Either<DomainError, List<DuplicateGroup>>> {
        return blocks.map { map ->
            val groups = map.values
                .groupBy { ContentHasher.sha256ForContent(it.content) }
                .filter { it.value.size > 1 }
                .map { (hash, candidates) ->
                    candidates.groupBy { it.content }
                        .filter { it.value.size > 1 }
                        .map { (_, trueGroup) ->
                            DuplicateGroup(contentHash = hash, blocks = trueGroup)
                        }
                }
                .flatten()
                .take(limit)
            groups.right()
        }
    }
}

@OptIn(DirectRepositoryWrite::class)
class InMemoryPageRepository : PageRepository {
    private val pages = MutableStateFlow<Map<String, Page>>(emptyMap())

    override fun getPages(limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            val result = map.values.sortedBy { it.name }.drop(offset).take(limit)
            result.right()
        }
    }

    override fun searchPages(query: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            val result = map.values
                .filter { it.name.contains(query, ignoreCase = true) }
                .sortedBy { it.name }
                .drop(offset)
                .take(limit)
            result.right()
        }
    }

    override fun getRecentPages(limit: Int): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            map.values.sortedByDescending { it.updatedAt }.take(limit).right()
        }
    }

    override fun getFavoritePages(): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            map.values.filter { it.isFavorite }.sortedBy { it.name }.right()
        }
    }

    override fun getPagesFiltered(filter: SelectionFilter, limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> =
        pages.map { it.values.filteredAndSorted(filter).drop(offset).take(limit).right() }

    override suspend fun countPagesFiltered(filter: SelectionFilter): Either<DomainError, Long> =
        pages.value.values.count(filter::matches).toLong().right()

    override suspend fun getPagesAmong(filter: SelectionFilter, uuids: Collection<PageUuid>): Either<DomainError, List<Page>> {
        val wanted = uuids.mapTo(HashSet()) { it.value }
        return pages.value.values.filter { it.uuid.value in wanted && filter.matches(it) }.right()
    }

    override fun getUnloadedPages(limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            map.values.filter { !it.isContentLoaded }
                .sortedBy { it.uuid.value }.drop(offset).take(limit).right()
        }
    }

    override suspend fun countUnloadedPages(): Either<DomainError, Long> =
        pages.value.values.count { !it.isContentLoaded }.toLong().right()

    override fun getPageNameEntries(): Flow<Either<DomainError, List<PageNameEntry>>> {
        return pages.map { map ->
            map.values.map { PageNameEntry(it.name, it.isJournal) }.right()
        }
    }

    override suspend fun getPagesByNames(names: Collection<String>): Either<DomainError, List<Page>> {
        val lower = names.mapTo(HashSet()) { it.lowercase() }
        return pages.value.values.filter { it.name.lowercase() in lower }.right()
    }

    override suspend fun getJournalPagesByDates(
        dates: Collection<kotlinx.datetime.LocalDate>,
    ): Either<DomainError, List<Page>> {
        val dateSet = dates.toHashSet()
        return pages.value.values.filter { it.journalDate != null && it.journalDate in dateSet }.right()
    }

    override fun getPagesWithProperty(key: String, value: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> =
        pages.map { map ->
            map.values.filter { it.properties[key] == value }.sortedBy { it.name }.drop(offset).take(limit).right()
        }.distinctUntilChanged()

    override fun getJournalPages(limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            val journals = map.values
                .filter { it.isJournal && it.journalDate != null }
                .sortedByDescending { it.journalDate }
                .drop(offset)
                .take(limit)
            journals.right()
        }
    }

    override fun getJournalPageByDate(date: kotlinx.datetime.LocalDate): Flow<Either<DomainError, Page?>> {
        return pages.map { map ->
            map.values.find { it.journalDate == date }.right()
        }
    }

    override fun getPageByUuid(uuid: PageUuid): Flow<Either<DomainError, Page?>> {
        return pages.map { map ->
            map[uuid.value].right()
        }
    }

    override fun getPageByName(name: String): Flow<Either<DomainError, Page?>> {
        return pages.map { map ->
            val page = map.values.find { page ->
                page.name.equals(name, ignoreCase = true) ||
                    page.properties[BlockPropertyKeys.ALIAS]?.split(",")?.any { it.trim().equals(name, ignoreCase = true) } == true
            }
            page.right()
        }
    }

    override fun getPagesInNamespace(namespace: String): Flow<Either<DomainError, List<Page>>> {
        return pages.map { map ->
            map.values.filter { it.namespace == namespace }.right()
        }
    }

    override suspend fun savePage(page: Page): Either<DomainError, Unit> {
        val current = pages.value.toMutableMap()
        current[page.uuid.value] = page
        pages.value = current
        return Unit.right()
    }

    override suspend fun savePages(pageList: List<Page>): Either<DomainError, Unit> {
        val current = pages.value.toMutableMap()
        pageList.forEach { current[it.uuid.value] = it }
        pages.value = current
        return Unit.right()
    }

    override suspend fun deletePage(pageUuid: PageUuid): Either<DomainError, Unit> {
        val current = pages.value.toMutableMap()
        current.remove(pageUuid.value)
        pages.value = current
        return Unit.right()
    }

    override suspend fun renamePage(pageUuid: PageUuid, newName: String): Either<DomainError, Unit> {
        val current = pages.value.toMutableMap()
        val page = current[pageUuid.value] ?: return DomainError.DatabaseError.WriteFailed("Page not found").left()
        current[pageUuid.value] = page.copy(name = newName, updatedAt = kotlin.time.Clock.System.now())
        pages.value = current
        return Unit.right()
    }

    override suspend fun toggleFavorite(pageUuid: PageUuid): Either<DomainError, Unit> {
        val current = pages.value.toMutableMap()
        val page = current[pageUuid.value] ?: return DomainError.DatabaseError.WriteFailed("Page not found").left()
        current[pageUuid.value] = page.copy(isFavorite = !page.isFavorite)
        pages.value = current
        return Unit.right()
    }

    override fun countPages(): Flow<Either<DomainError, Long>> {
        return pages.map { it.size.toLong().right() }
    }

    override suspend fun clear() {
        pages.value = emptyMap()
    }
}

@OptIn(DirectRepositoryWrite::class)
class InMemoryPropertyRepository : PropertyRepository {
    override fun getPropertiesForBlock(blockUuid: BlockUuid): Flow<Either<DomainError, List<Property>>> = flowOf(emptyList<Property>().right())
    override fun getProperty(blockUuid: BlockUuid, key: String): Flow<Either<DomainError, Property?>> = flowOf((null as Property?).right())
    override suspend fun saveProperty(property: Property): Either<DomainError, Unit> = Unit.right()
    override suspend fun deleteProperty(blockUuid: BlockUuid, key: String): Either<DomainError, Unit> = Unit.right()
    override fun getBlocksWithPropertyKey(key: String): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())
    override fun getBlocksWithPropertyValue(key: String, value: String): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())
}

@OptIn(DirectRepositoryWrite::class)
class InMemoryReferenceRepository : ReferenceRepository {
    override fun getOutgoingReferences(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())
    override fun getIncomingReferences(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())
    override fun getAllReferences(blockUuid: BlockUuid): Flow<Either<DomainError, BlockReferences>> = flowOf(BlockReferences(emptyList(), emptyList()).right())
    override suspend fun addReference(fromBlockUuid: BlockUuid, toBlockUuid: BlockUuid): Either<DomainError, Unit> = Unit.right()
    override suspend fun removeReference(fromBlockUuid: BlockUuid, toBlockUuid: BlockUuid): Either<DomainError, Unit> = Unit.right()
    override fun getOrphanedBlocks(): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())
    override fun getMostConnectedBlocks(limit: Int): Flow<Either<DomainError, List<BlockWithReferenceCount>>> = flowOf(emptyList<BlockWithReferenceCount>().right())
}

class InMemorySearchRepository(
    private val pageRepository: PageRepository? = null,
    private val blockRepository: BlockRepository? = null
) : SearchRepository {
    override fun searchBlocksByContent(query: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Block>>> {
        if (blockRepository == null || query.isEmpty()) return flowOf(emptyList<Block>().right())
        return blockRepository.searchBlocksByContent(query, limit, offset)
    }

    override fun searchPagesByTitle(query: String, limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> {
        if (pageRepository == null || query.isEmpty()) return flowOf(emptyList<Page>().right())
        // Test backend: one-shot bounded-batch snapshot (the alias-property filter has no
        // SQL equivalent here). Production search uses FTS-backed repositories.
        return flow {
            emit(
                pageRepository.getAllPagesSnapshot().map { pages ->
                    pages.filter {
                        it.name.contains(query, ignoreCase = true) ||
                            it.properties[BlockPropertyKeys.ALIAS]?.contains(query, ignoreCase = true) == true
                    }.drop(offset).take(limit)
                }
            )
        }
    }

    override fun findBlocksReferencing(blockUuid: BlockUuid): Flow<Either<DomainError, List<Block>>> = flowOf(emptyList<Block>().right())

    override fun searchWithFilters(searchRequest: SearchRequest): Flow<Either<DomainError, SearchResult>> {
        if (searchRequest.query == null) return flowOf(SearchResult(emptyList(), emptyList(), totalCount = 0, hasMore = false).right())

        return searchPagesByTitle(searchRequest.query, searchRequest.limit).map { pagesRes ->
            val pages = pagesRes.fold({ emptyList() }, { it })
            SearchResult(emptyList(), pages, totalCount = pages.size, hasMore = false).right()
        }
    }

    /** In-memory visit store for testing — maps pageUuid to last_visited_at epoch ms. */
    internal val visitMap: MutableMap<String, Long> = mutableMapOf()

    @DirectRepositoryWrite
    override suspend fun recordPageVisit(pageUuid: PageUuid): Either<DomainError, Unit> {
        visitMap[pageUuid.value] = kotlin.time.Clock.System.now().toEpochMilliseconds()
        return Unit.right()
    }

    @DirectRepositoryWrite
    override suspend fun rebuildFts(): Either<DomainError, Unit> = Unit.right()

    @DirectRepositoryWrite
    override suspend fun integrityCheckFts(): Either<DomainError, Unit> = Unit.right()
}
