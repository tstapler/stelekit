package dev.stapler.stelekit.repository

import arrow.core.Either
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.model.BlockUuid

/**
 * Structural rearrangement operations on the block tree.
 * All methods are gated behind [DirectRepositoryWrite] and must be routed
 * through [dev.stapler.stelekit.db.DatabaseWriteActor].
 */
interface BlockStructureRepository {

    /**
     * Move a block to a new parent and/or position
     */
    @DirectRepositoryWrite
    suspend fun moveBlock(blockUuid: BlockUuid, newParentUuid: BlockUuid?, newPosition: String): Either<DomainError, Unit>

    /**
     * Indent a block (move it to be a child of its preceding sibling)
     */
    @DirectRepositoryWrite
    suspend fun indentBlock(blockUuid: BlockUuid): Either<DomainError, Unit>

    /**
     * Outdent a block (move it to be a sibling of its parent)
     */
    @DirectRepositoryWrite
    suspend fun outdentBlock(blockUuid: BlockUuid): Either<DomainError, Unit>

    /**
     * Move a block up among its siblings
     */
    @DirectRepositoryWrite
    suspend fun moveBlockUp(blockUuid: BlockUuid): Either<DomainError, Unit>

    /**
     * Move a block down among its siblings
     */
    @DirectRepositoryWrite
    suspend fun moveBlockDown(blockUuid: BlockUuid): Either<DomainError, Unit>
}

/** True when [newParentUuid] is [blockUuid] or one of its descendants; [parentOf] walks up the tree. */
internal suspend fun wouldCreateCycle(
    blockUuid: BlockUuid,
    newParentUuid: BlockUuid?,
    parentOf: suspend (BlockUuid) -> BlockUuid?,
): Boolean {
    val seen = mutableSetOf<BlockUuid>()
    var current = newParentUuid
    while (current != null && seen.add(current)) {
        if (current == blockUuid) return true
        current = parentOf(current)
    }
    return false
}

internal val MOVE_CYCLE_ERROR = DomainError.ValidationError.ConstraintViolation("A block cannot move under itself")
