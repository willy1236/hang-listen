package dev.willy1236.hanglisten

import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun File.writeAtomically(write: (OutputStream) -> Unit) {
    val target = absoluteFile.toPath()
    val temporary = Files.createTempFile(target.parent, "$name-", ".tmp")
    try {
        Files.newOutputStream(temporary).buffered().use(write)
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temporary)
    }
}
