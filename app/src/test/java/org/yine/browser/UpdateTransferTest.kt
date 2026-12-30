package org.yine.browser

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.yine.browser.data.AppRelease
import org.yine.browser.data.UpdateTransfer

class UpdateTransferTest {
    @get:Rule val folder=TemporaryFolder()
    private val bytes=ByteArray(172003) { (it*13).toByte() }

    @Test fun interruptedDownloadCanResumeWithExactContentRange() {
        val file=folder.newFile()
        val split=100023
        val size=bytes.size.toLong()
        val interrupted=bytes.copyOf(split)
        val tail=bytes.copyOfRange(split,bytes.size)
        assertThrows(IOException::class.java) {
            runBlocking {
                UpdateTransfer.copy(file,interrupted.inputStream(),0,size,null,size*2) { _,_-> }
            }
        }
        assertArrayEquals(interrupted,file.readBytes())
        var received=0L
        runBlocking {
            UpdateTransfer.copy(file,tail.inputStream(),file.length(),tail.size.toLong(),"bytes 100023-172002/172003",size*2) { done,total->
                assertEquals(size,total)
                received=done
            }
        }
        assertEquals(size,received)
        assertArrayEquals(bytes,file.readBytes())
    }

    @Test fun completeResponseOverwritesInsteadOfAppendingWhenServerIgnoresRange() {
        val file=folder.newFile()
        file.writeBytes(ByteArray(70003))
        runBlocking { UpdateTransfer.copy(file,bytes.inputStream(),0,-1,null,500000) { _,_-> } }
        assertArrayEquals(bytes,file.readBytes())
    }

    @Test fun rejectsWrongRangesWithoutTouchingLocalBytes() {
        val file=folder.newFile()
        val prefix=bytes.copyOf(10)
        file.writeBytes(prefix)
        for (range in listOf(null,"bytes 9-19/20","bytes 10-19/21","bytes 10-20/21",
            "bytes 10-19/*","bytes 10-19/99999999999999999999","bytes 0-9/10")) {
            assertThrows(UpdateTransfer.RetryFull::class.java) {
                runBlocking { UpdateTransfer.copy(file,prefix.inputStream(),10,10,range,500000) { _,_-> } }
            }
            assertArrayEquals(prefix,file.readBytes())
        }
    }

    @Test fun neverAcceptsAnEmptyOversizedTruncatedOrOverlongResponse() {
        for (length in listOf(0L,AppRelease.MAX_APK+1,69L,bytes.size+1L)) {
            assertThrows(IOException::class.java) {
                runBlocking { UpdateTransfer.copy(folder.newFile(),bytes.inputStream(),0,length,null,500000) { _,_-> } }
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking { UpdateTransfer.copy(folder.newFile(),ByteArray(0).inputStream(),0,-1,null,500000) { _,_-> } }
        }
        assertThrows(UpdateTransfer.NoSpace::class.java) {
            runBlocking { UpdateTransfer.copy(folder.newFile(),bytes.inputStream(),0,bytes.size.toLong(),null,1024) { _,_-> } }
        }
    }

    @Test fun pauseKeepsOnlyTheReceivedPrefix() {
        val file=folder.newFile()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                UpdateTransfer.copy(file,bytes.inputStream(),0,-1,null,500000) { _,_->throw CancellationException() }
            }
        }
        assertTrue(file.length() in 1L until bytes.size.toLong())
        assertArrayEquals(bytes.copyOf(file.length().toInt()),file.readBytes())
    }
}
