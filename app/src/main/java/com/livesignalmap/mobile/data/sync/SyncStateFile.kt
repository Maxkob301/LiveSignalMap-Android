package com.livesignalmap.mobile.data.sync

import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

// Each file has one writer in the application process and lives under noBackupFilesDir.
internal class SyncStateFile(private val file: File) {
    fun read(): String? = try {
        String(Files.readAllBytes(file.toPath()), Charsets.UTF_8)
    } catch (_: NoSuchFileException) {
        null
    }

    fun write(value: String) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            temporary.outputStream().use { output ->
                output.write(value.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }
}
