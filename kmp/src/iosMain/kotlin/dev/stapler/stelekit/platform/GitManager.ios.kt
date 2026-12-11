package dev.stapler.stelekit.platform

import arrow.core.Either
import arrow.core.left
import dev.stapler.stelekit.error.DomainError

actual object GitManagerFactory {
    actual fun create(): GitManager = UnsupportedIosGitManager
}

private object UnsupportedIosGitManager : GitManager {
    private const val MESSAGE = "Git sync is not available on iOS yet"

    override suspend fun commit(message: String): GitResult<String> = GitResult.Error(MESSAGE)
    override suspend fun push(): Either<DomainError, Unit> = DomainError.GitError.NotSupported("iOS").left()
    override suspend fun pull(): Either<DomainError, Unit> = DomainError.GitError.NotSupported("iOS").left()
    override suspend fun status(): GitResult<String> = GitResult.Error(MESSAGE)
    override suspend fun isDirty(): GitResult<Boolean> = GitResult.Error(MESSAGE)
}
