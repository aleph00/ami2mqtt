package fr.aleph00.amidiag

import java.io.*

internal interface ArchiveRemote {
    fun size(name: String): Long?
    fun read(name: String): InputStream
    fun append(name: String): OutputStream
    fun link(existing: String, new: String)
    fun removeTemporary(name: String)
}

internal class ArchiveConflict(val file: String) : IOException()

internal fun InputStream.hash(length: Long, allowed: () -> Boolean): String {
    val digest = sha256()
    val buffer = ByteArray(65536)
    var left = length
    while (left > 0) {
        check(allowed())
        val n = read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
        if (n < 0) throw EOFException()
        digest.update(buffer, 0, n)
        left -= n
    }
    return digest.digest().hex()
}

/** One scratch tar at a time. Never modify a source segment or truncate a remote file. */
internal fun TripArchive.transfer(
    remote: ArchiveRemote, destination: String, cache: File, allowed: () -> Boolean
) {
    check(allowed())
    val tar = File.createTempFile("amidiag-", ".tar", cache)
    try {
        val digest = build(tar, allowed)
        fun verify(file: String, length: Long, expected: String) {
            check(allowed())
            if (remote.size(file) != length || remote.read(file).use {
                it.hash(length, allowed) != expected || it.read() != -1
            }) throw ArchiveConflict(file)
        }
        check(allowed())
        if (remote.size(name) == null) {
            val part = "$name.part"
            val offset = remote.size(part) ?: 0L
            if (offset > tar.length()) throw ArchiveConflict(part)
            if (offset > 0) verify(part, offset, tar.inputStream().use { it.hash(offset, allowed) })
            if (offset < tar.length()) {
                check(allowed())
                tar.inputStream().use { input ->
                    check(input.skip(offset) == offset)
                    remote.append(part).use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            check(allowed())
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
            verify(part, tar.length(), digest)
            check(allowed())
            // OpenSSH's POSIX rename can overwrite a concurrent upload. link fails if name exists.
            remote.link(part, name)
            remote.removeTemporary(part)
        }
        verify(name, tar.length(), digest)
        check(allowed())
        confirm(destination, digest)
    } finally {
        tar.delete()
    }
}
