package com.example.test1.data.image

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The response-art cache key is the contract between the Play Table
 * (which writes `"<sessionId>-<turnNumber>.png"`) and the Scene Banner
 * (which fades the art in via [ReadyResponseArt]). One canonical format.
 */
class ResponseImageCacheTest {

    @Test
    fun `key joins session and turn number with a dash`() {
        assertEquals("42-7", ResponseImageCache.key(42L, 7))
    }

    @Test
    fun `key is stable across calls`() {
        assertEquals(ResponseImageCache.key(9L, 1), ResponseImageCache.key(9L, 1))
    }
}