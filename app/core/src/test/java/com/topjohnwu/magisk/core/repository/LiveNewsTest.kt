package com.topjohnwu.magisk.core.repository

import com.topjohnwu.magisk.core.Const
import com.topjohnwu.magisk.core.di.createApiService
import com.topjohnwu.magisk.core.di.createRetrofit
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/** Opt in with UL_LIVE_NEWS=1. Only public release metadata, no updates are installed. */
class LiveNewsTest {
    @Test fun fetchReleaseMetadataOverHttps() {
        assumeTrue(System.getenv("UL_LIVE_NEWS") == "1")
        val responses = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .callTimeout(35, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                check(request.url.isHttps && request.url.host == "api.github.com")
                check(request.method == "GET")
                val response = chain.proceed(request)
                responses += "HTTP ${response.code} ${response.handshake?.tlsVersion}"
                response
            }.build()
        try {
            val builder = createRetrofit(client)
            val service = NetworkService(
                createApiService(builder, Const.Url.INVALID_URL),
                createApiService(builder, Const.Url.GITHUB_API_URL)
            )
            runBlocking {
                for (channel in listOf("stable","beta")) {
                    val duration = measureTimeMillis {
                        val item = if (channel == "stable") service.fetchStableUpdate() else service.fetchBetaUpdate()
                        assertTrue(item.version.isNotBlank())
                        assertTrue(item.versionCode > 0)
                        assertTrue(item.link.startsWith("https://github.com/topjohnwu/Magisk/releases/download/"))
                        assertTrue(item.link.endsWith(".apk"))
                        assertTrue(item.note.isNotBlank())
                    }
                    println("Live news $channel " + responses.last() + " " + duration + " ms")
                }
            }
            assertEquals(2, responses.size)
            assertTrue(responses.all { it.startsWith("HTTP 200 TLS_") })
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }
}
