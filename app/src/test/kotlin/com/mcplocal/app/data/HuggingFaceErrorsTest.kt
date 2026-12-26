package com.mcplocal.app.data

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HuggingFaceErrorsTest {
    @Test fun `no network reads as offline`() {
        assertTrue(isOfflineFailure(UnknownHostException("huggingface.co")))
        assertTrue(isOfflineFailure(ConnectException("failed to connect")))
        assertTrue(isOfflineFailure(IOException("wrapped", UnknownHostException())))
        assertTrue(friendlyDownloadError(UnknownHostException("x")).startsWith("You're offline"))
    }

    @Test fun `timeouts and full storage get plain words`() {
        assertFalse(isOfflineFailure(SocketTimeoutException("timeout")))
        assertTrue(friendlyDownloadError(SocketTimeoutException("timeout")).contains("picks up where it stopped"))
        assertTrue(friendlyDownloadError(IOException("write failed: ENOSPC (No space left on device)")).contains("ran out of storage"))
    }

    @Test fun `our own messages pass through`() {
        assertEquals("That file isn't in the repository any more.", friendlyDownloadError(IOException("That file isn't in the repository any more.")))
        assertEquals("Something went wrong. Try again.", friendlyDownloadError(IllegalStateException()))
    }
}
