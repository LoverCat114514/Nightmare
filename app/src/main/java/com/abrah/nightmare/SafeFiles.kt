package com.abrah.nightmare

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * ⭐ Audit V2-3: copy [open]'s bytes to [target] through `<name>.part`, moved over the target only when whole.
 * A LoRA or embedding import wrote straight onto the real name, so a read that broke part way (a cloud document, a
 * full disk) left a cut file under it and destroyed the one it replaced. ⚠ Blocking. The part never outlives the call.
 * ⚠⚠ [replace] false (the LoRA and embedding imports, which pick a free name first: "keep both, add _2"): a file that
 * appeared under [target] since is never replaced; the move throws (FileAlreadyExistsException) and the part goes.
 * [verify] reads the whole part before the move and throws to refuse it (the music import reads its header again).
 * ⚠ A 1 MiB buffer: imports are gigabytes.
 */
internal fun copyWhole(target: File, replace: Boolean = true, verify: (File) -> Unit = {}, open: () -> InputStream?) {
    val part = File(target.parentFile, target.name + ".part")
    try {
        (open() ?: throw IOException("could not read that file")).use { input ->
            part.outputStream().use { input.copyTo(it, 1 shl 20) }
        }
        verify(part)
        if (replace) Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        else Files.move(part.toPath(), target.toPath())
    } finally {
        part.delete()
    }
}
