package io.github.shoalapps.cuttlecinema.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Moves this file to where [other] is, in its place. Windows doesn't let `renameTo` do that. */
internal fun File.replaces(other: File): Boolean =
    runCatching { Files.move(toPath(), other.toPath(), StandardCopyOption.REPLACE_EXISTING) }.isSuccess
