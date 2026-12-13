package dev.stapler.stelekit.codegen

import app.cash.sqldelight.core.SqlDelightCompilationUnit
import app.cash.sqldelight.core.SqlDelightDatabaseName
import app.cash.sqldelight.core.SqlDelightDatabaseProperties
import app.cash.sqldelight.core.SqlDelightEnvironment
import app.cash.sqldelight.core.SqlDelightSourceFolder
import app.cash.sqldelight.dialect.api.SqlDelightDialect
import java.io.File
import java.util.ServiceLoader

private class Folder(override val folder: File) : SqlDelightSourceFolder {
    override val dependency = false
}

private class Unit_(source: File, override val outputDirectoryFile: File) : SqlDelightCompilationUnit {
    override val name = "commonMain"
    override val sourceFolders: Set<SqlDelightSourceFolder> = setOf(Folder(source))
}

private class Properties(
    override val className: String,
    unit: SqlDelightCompilationUnit,
    override val rootDirectory: File,
) : SqlDelightDatabaseProperties {
    override val packageName = "dev.stapler.stelekit.db"
    override val compilationUnits = listOf(unit)
    override val dependencies = emptyList<SqlDelightDatabaseName>()
    override val deriveSchemaFromMigrations = false
    override val treatNullAsUnknownForEquality = false
    override val generateAsync = true
    override val expandSelectStar = true
}

/** What the Gradle plugin's GenerateInterfaces worker does for one database. */
fun generateSqlDelight(database: String, source: File, output: File) {
    require(source.isDirectory) { "no SQLDelight sources at $source" }
    val unit = Unit_(source, output)
    val environment = SqlDelightEnvironment(
        properties = Properties(database, unit, source),
        compilationUnit = unit,
        verifyMigrations = false,
        dialect = ServiceLoader.load(SqlDelightDialect::class.java).first(),
        // The Gradle project name, which names the generated implementation package.
        moduleName = "kmp",
    )
    val status = environment.generateSqlDelightFiles {}
    if (status is SqlDelightEnvironment.CompilationStatus.Failure) {
        error("SQLDelight failed for $database:\n" + status.errors.joinToString("\n"))
    }
}
