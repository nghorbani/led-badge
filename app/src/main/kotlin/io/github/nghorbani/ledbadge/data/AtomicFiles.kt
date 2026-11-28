package io.github.nghorbani.ledbadge.data

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Whole-file writes that never leave a half-written file: the bytes go to a uniquely named temp
 * file next to the target, are synced to disk, and the temp file is then moved over the target in
 * one step. A crash or an exception during the write keeps the last good file.
 */
object AtomicFiles {
    fun write(file: File, bytes: ByteArray) = write(file) { it.write(bytes) }

    fun write(file: File, body: (OutputStream) -> Unit) {
        val dir = file.absoluteFile.parentFile
        dir.mkdirs()
        val temp = File.createTempFile(".${file.name}.", ".tmp", dir)
        try {
            FileOutputStream(temp).use { out ->
                body(out)
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }
}
