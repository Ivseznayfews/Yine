package org.yine.browser.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Resume only from a byte offset confirmed by the server. If a relay ignores
 * Range and supplies a whole file, truncate the partial download before writing.
 * Final digest and package verification are independent of this transfer code.
 */
internal object UpdateTransfer {
    class NoSpace : Exception()
    class RetryFull : IOException()
    private val range=Regex("""bytes ([0-9]+)-([0-9]+)/([0-9]+)""",RegexOption.IGNORE_CASE)

    private fun total(offset: Long, length: Long, contentRange: String?): Long {
        if (length!= -1L && length !in 1..AppRelease.MAX_APK) throw RetryFull()
        if (offset==0L && contentRange==null) return length
        val parts=range.matchEntire(contentRange.orEmpty().trim())?.groupValues ?: throw RetryFull()
        val start=parts[1].toLongOrNull() ?: throw RetryFull()
        val end=parts[2].toLongOrNull() ?: throw RetryFull()
        val size=parts[3].toLongOrNull() ?: throw RetryFull()
        if (start!=offset || size !in 1..AppRelease.MAX_APK || end!=size-1 || end<start ||
            (length>=0 && length!=size-start)) throw RetryFull()
        return size
    }

    suspend fun copy(file: File, input: InputStream, offset: Long, length: Long, contentRange: String?,
                     available: Long, progress: (Long,Long)->Unit) {
        val size=total(offset,length,contentRange)
        if (offset>0 && file.length()!=offset) throw RetryFull()
        if (available<=0 || size*2>available) throw NoSpace()
        val buffer=ByteArray(64*1024)
        var written=offset
        var last=-1L
        FileOutputStream(file,offset>0).buffered().use { output ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(buffer)
                if (n<0) break
                written+=n
                if (written>AppRelease.MAX_APK || (size>0 && written>size)) throw RetryFull()
                if (written*2>available) throw NoSpace()
                output.write(buffer,0,n)
                val mark=if (size>0) 100*written/size else written/(512*1024)
                if (mark!=last) { progress(written,size); last=mark }
            }
            if (written==0L || size>0 && written!=size) throw IOException("Incomplete response")
        }
    }
}
