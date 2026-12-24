package org.readera.openreadera.sync

import okhttp3.MultipartBody
import org.junit.Assert.assertEquals
import org.junit.Test

class DriveStateUploadRequestTest {
    private val body = MultipartBody.Builder("boundary").addFormDataPart("state", "{}").build()

    @Test fun createsWithPostAndUpdatesTheExistingFileWithPatch() {
        val create = stateUploadRequest("token", null, body)
        assertEquals("POST", create.method)
        assertEquals("/upload/drive/v3/files", create.url.encodedPath)

        val update = stateUploadRequest("token", "file-1", body)
        assertEquals("PATCH", update.method)
        assertEquals("/upload/drive/v3/files/file-1", update.url.encodedPath)
        assertEquals("multipart", update.url.queryParameter("uploadType"))
    }
}
