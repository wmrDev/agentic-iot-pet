package pet.auth

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal fun discardUncommittedLegacyLogin(legacy: Path, backup: Path, temporary: Path): Boolean {
    if (!Files.notExists(legacy, NOFOLLOW_LINKS) || !Files.notExists(backup, NOFOLLOW_LINKS)) return false
    Files.deleteIfExists(temporary)
    return true
}
