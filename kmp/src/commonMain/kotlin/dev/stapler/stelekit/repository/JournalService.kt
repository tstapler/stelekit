package dev.stapler.stelekit.repository

import arrow.core.Either
import arrow.core.right
import dev.stapler.stelekit.error.DomainError

import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.util.FractionalIndexing
import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * SAM interface used by GraphLoader to resolve journal pages by date.
 * Decouples the db package from the repository package to avoid circular dependencies.
 */
fun interface JournalDateResolver {
    suspend fun getPageByJournalDate(date: LocalDate): Page?

    /** Section-aware lookup; defaults to global lookup for backward compatibility. */
    suspend fun getJournalPageByDateAndSection(date: LocalDate, sectionId: String): Page? =
        getPageByJournalDate(date)
}

/**
 * Owns all journal-domain logic: querying, ensuring today's entry exists, etc.
 * Delegates storage to PageRepository and BlockRepository.
 *
 * This is the single place that knows about journal-page semantics.
 * All callers (GraphLoader, JournalsViewModel, StelekitViewModel) should depend on this
 * rather than on PageRepository's journal methods.
 */
class JournalService(
    private val pageRepository: PageRepository,
    private val blockRepository: BlockRepository,
    private val writeActor: DatabaseWriteActor? = null,
    private val clock: Clock = Clock.System,
) : JournalDateResolver {

    private val logger = Logger("JournalService")
    private val mutex = Mutex()

    // ---- JournalDateResolver (for GraphLoader) ----

    override suspend fun getPageByJournalDate(date: LocalDate): Page? {
        // Check by date first, then by both name formats to catch duplicates
        val byDate = pageRepository.getJournalPageByDate(date).first().getOrNull()
        if (byDate != null) return byDate

        // Fallback: name-based lookup for cases where journalDate column isn't set
        val hyphenName = date.toString()
        val underscoreName = hyphenName.replace('-', '_')
        return pageRepository.getPageByName(hyphenName).first().getOrNull()
            ?: pageRepository.getPageByName(underscoreName).first().getOrNull()
    }

    override suspend fun getJournalPageByDateAndSection(date: LocalDate, sectionId: String): Page? =
        pageRepository.getJournalPageByDateAndSection(date, sectionId).first().getOrNull()

    // ---- Journal queries ----

    fun getJournalPageByDate(date: LocalDate): Flow<Either<DomainError, Page?>> =
        pageRepository.getJournalPageByDate(date)

    fun getJournalPages(limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> =
        pageRepository.getJournalPages(limit, offset)

    fun getJournalPagesBySections(
        activeSectionIds: List<String>,
        limit: Int,
        offset: Int,
    ): Flow<Either<DomainError, List<Page>>> {
        if (activeSectionIds.isEmpty()) return pageRepository.getJournalPages(limit, offset)
        // SectionId.Global maps to "" in the DB; include it by adding "" to the allowed set.
        val allowedIds = buildSet { add(""); addAll(activeSectionIds) }
        return pageRepository.getJournalPages(limit, offset).map { result ->
            result.map { pages -> pages.filter { it.sectionId.toDbString() in allowedIds } }
        }
    }

    // ---- Today's journal creation ----

    /**
     * Idempotently ensures today's journal page exists in the repository.
     * Guarded by a Mutex so concurrent calls from multiple coroutines create exactly one page.
     *
     * If duplicate pages exist for today (e.g. from a prior race between GraphLoader and
     * an eager ensureTodayJournal), they are merged: the page with real content is kept,
     * and empty duplicates are deleted.
     *
     * @return the canonical journal [Page] for today.
     */
    suspend fun ensureTodayJournal(): Page =
        ensureJournal(clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date)

    /** [ensureTodayJournal] for another day, e.g. the day a capture was made that is only added later. */
    suspend fun ensureJournal(today: LocalDate): Page = mutex.withLock {
        val hyphenName = today.toString()
        val underscoreName = hyphenName.replace('-', '_')

        // Gather all candidate pages for today across date and both name formats
        val byDate = pageRepository.getJournalPageByDate(today).first().getOrNull()
        val byHyphen = pageRepository.getPageByName(hyphenName).first().getOrNull()
        val byUnderscore = pageRepository.getPageByName(underscoreName).first().getOrNull()
        val candidates = listOfNotNull(byDate, byHyphen, byUnderscore).distinctBy { it.uuid }

        if (candidates.size > 1) {
            val merged = mergeDuplicateJournalPages(candidates, today)
            return@withLock if (merged.journalDate == null) healJournalDate(merged, today) else merged
        }
        if (candidates.size == 1) {
            val page = candidates.first()
            return@withLock if (page.journalDate == null) healJournalDate(page, today) else page
        }

        // No page exists — create one
        val pageUuid = PageUuid(UuidGenerator.generateV7())
        val newPage = Page(
            uuid = pageUuid,
            name = underscoreName,
            createdAt = today.atStartOfDayIn(TimeZone.currentSystemDefault()),
            updatedAt = clock.now(),
            isJournal = true,
            journalDate = today
        )
        val initialBlock = Block(
            uuid = BlockUuid(UuidGenerator.generateV7()),
            pageUuid = pageUuid,
            content = "",
            position = "a0",
            createdAt = clock.now(),
            updatedAt = clock.now()
        )
        if (writeActor != null) {
            @OptIn(DirectRepositoryWrite::class)
            writeActor.execute {
                val r = pageRepository.savePage(newPage)
                if (r.isLeft()) return@execute r
                blockRepository.saveBlock(initialBlock)
            }
        } else {
            @OptIn(DirectRepositoryWrite::class)
            pageRepository.savePage(newPage)
            @OptIn(DirectRepositoryWrite::class)
            blockRepository.saveBlock(initialBlock)
        }

        newPage
    }

    /**
     * Appends a new block with [content] to today's journal page.
     * Creates the journal page if it does not yet exist.
     */
    suspend fun appendToToday(content: String) {
        appendBlockToPage(ensureTodayJournal(), content)
    }

    /**
     * Appends a new block with [content] to the page identified by [pageUuid].
     * Falls back to today's journal if [pageUuid] resolves to no page.
     */
    suspend fun appendToPage(pageUuid: PageUuid, content: String) {
        val page = pageRepository.getPageByUuid(pageUuid).first().getOrNull()
        if (page == null) {
            appendToToday(content)
            return
        }
        appendBlockToPage(page, content)
    }

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun appendBlockToPage(page: Page, content: String) {
        val blocks = blockRepository.getBlocksForPage(page.uuid).first().getOrNull() ?: emptyList()
        val nextPosition = FractionalIndexing.generateKeyBetween(blocks.maxByOrNull { it.position }?.position, null)
        val newBlock = Block(
            uuid = BlockUuid(UuidGenerator.generateV7()),
            pageUuid = page.uuid,
            content = content,
            position = nextPosition,
            createdAt = clock.now(),
            updatedAt = clock.now(),
        )
        if (writeActor != null) {
            writeActor.saveBlock(newBlock)
        } else {
            blockRepository.saveBlock(newBlock)
        }
    }

    /**
     * Creates a new page with [title] and inserts [content] as its first block.
     * If a page with that exact title already exists, appends [content] to it instead.
     *
     * @return the [Page] that was created or found.
     */
    @OptIn(DirectRepositoryWrite::class)
    suspend fun createTranscriptPage(title: String, content: String): Page {
        val existing = pageRepository.getPageByName(title).first().getOrNull()
        if (existing != null) {
            appendToPage(existing.uuid, content)
            return existing
        }
        val pageUuid = PageUuid(UuidGenerator.generateV7())
        val newPage = Page(
            uuid = pageUuid,
            name = title,
            createdAt = clock.now(),
            updatedAt = clock.now(),
            isJournal = false,
        )
        val newBlock = Block(
            uuid = BlockUuid(UuidGenerator.generateV7()),
            pageUuid = pageUuid,
            content = content,
            position = "a0",
            createdAt = clock.now(),
            updatedAt = clock.now(),
        )
        if (writeActor != null) {
            writeActor.execute {
                val r = pageRepository.savePage(newPage)
                if (r.isLeft()) return@execute r
                blockRepository.saveBlock(newBlock)
            }
        } else {
            pageRepository.savePage(newPage)
            blockRepository.saveBlock(newBlock)
        }
        return newPage
    }

    /** Returns the name of the page with [uuid], or null if not found. */
    suspend fun getPageNameByUuid(uuid: PageUuid): String? =
        pageRepository.getPageByUuid(uuid).first().getOrNull()?.name

    private suspend fun healJournalDate(page: Page, date: LocalDate): Page {
        logger.info("Healing missing journal_date for page ${page.uuid.value} (name=${page.name})")
        val healed = page.copy(journalDate = date, isJournal = true, updatedAt = clock.now())
        if (writeActor != null) {
            writeActor.savePage(healed)
        } else {
            @OptIn(DirectRepositoryWrite::class)
            pageRepository.savePage(healed)
        }
        return healed
    }

    /**
     * Merges duplicate journal pages for the same date.
     * Keeps the page with real (non-empty) content; deletes the others and
     * re-parents any orphaned non-empty blocks to the winner.
     */
    private suspend fun mergeDuplicateJournalPages(candidates: List<Page>, date: LocalDate): Page {
        logger.info("Found ${candidates.size} duplicate pages for $date — merging")

        // Score each candidate: prefer the one with non-empty blocks
        var keeper: Page = candidates.first()
        var keeperHasContent = false

        for (page in candidates) {
            val blocks = blockRepository.getBlocksForPage(page.uuid).first().getOrNull() ?: emptyList()
            val hasContent = blocks.any { it.content.isNotBlank() }
            if (hasContent && !keeperHasContent) {
                keeper = page
                keeperHasContent = true
            }
        }

        // Delete losers, salvaging any non-empty blocks — all per-page ops in one actor execute
        for (page in candidates) {
            if (page.uuid == keeper.uuid) continue

            val blocks = blockRepository.getBlocksForPage(page.uuid).first().getOrNull() ?: emptyList()
            if (writeActor != null) {
                @OptIn(DirectRepositoryWrite::class)
                writeActor.execute {
                    for (block in blocks) {
                        if (block.content.isNotBlank()) {
                            blockRepository.saveBlock(block.copy(pageUuid = keeper.uuid))
                        } else {
                            blockRepository.deleteBlock(block.uuid)
                        }
                    }
                    pageRepository.deletePage(page.uuid)
                    Unit.right()
                }
            } else {
                @OptIn(DirectRepositoryWrite::class)
                for (block in blocks) {
                    if (block.content.isNotBlank()) {
                        blockRepository.saveBlock(block.copy(pageUuid = keeper.uuid))
                    } else {
                        blockRepository.deleteBlock(block.uuid)
                    }
                }
                @OptIn(DirectRepositoryWrite::class)
                pageRepository.deletePage(page.uuid)
            }
            blocks.filter { it.content.isNotBlank() }.forEach {
                logger.info("Re-parented block ${it.uuid.value} to keeper page ${keeper.uuid.value}")
            }
            logger.info("Deleted duplicate page ${page.uuid.value} (name=${page.name})")
        }

        return keeper
    }
}
