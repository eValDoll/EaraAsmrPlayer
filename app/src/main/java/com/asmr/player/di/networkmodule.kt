package com.asmr.player.di

import com.asmr.player.i18n.appString
import com.asmr.player.R

import com.asmr.player.BuildConfig
import com.asmr.player.data.local.DeviceIdentityStore
import com.asmr.player.data.remote.api.AsmrOneApi
import com.asmr.player.data.remote.api.Asmr200Api
import com.asmr.player.data.remote.api.Asmr100Api
import com.asmr.player.data.remote.api.Asmr300Api
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Interceptor
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import javax.inject.Singleton
import javax.inject.Named

import com.asmr.player.data.remote.TrafficStatsInterceptor
import com.asmr.player.data.remote.NetworkHeaders
import com.asmr.player.data.remote.NetworkRouteManager
import com.asmr.player.subtitle.DEEPSEEK_TRANSLATION_CONCURRENCY
import com.asmr.player.util.MessageManager
import com.asmr.player.util.AppErrorMessageFormatter
import com.asmr.player.util.ASMR_ONE_SITE_FAILURE_MESSAGE
import com.asmr.player.util.DlsiteAntiHotlink
import com.asmr.player.util.JapaneseAsmrAntiHotlink
import com.google.gson.Gson
import java.io.IOException

internal const val DEEPSEEK_HTTP_CLIENT = "deepseek"
private val ASMR_ONE_SITE_DOMAINS = setOf("asmr.one", "asmr-100.com", "asmr-200.com", "asmr-300.com")

private val earaBackendHost: String?
    get() = BuildConfig.LISTEN_TOGETHER_BASE_URL
        .toHttpUrlOrNull()
        ?.host
        ?.lowercase()

private fun isEaraBackendHost(host: String): Boolean =
    earaBackendHost?.let { host == it } == true

internal fun networkServiceName(host: String): String = when {
    host == "play.dlsite.com" -> "DLsite Play"
    host == "dlsite.com" || host.endsWith(".dlsite.com") ||
        host == "dlsite.jp" || host.endsWith(".dlsite.jp") -> "DLsite"
    isEaraBackendHost(host) -> "Eara"
    host == "api.deepseek.com" -> "DeepSeek"
    host == "japaneseasmr.com" || host.endsWith(".japaneseasmr.com") -> "Japanese ASMR"
    else -> appString(R.string.remote_service)
}

internal fun createDeepSeekDispatcher(): Dispatcher = Dispatcher().apply {
    maxRequests = DEEPSEEK_TRANSLATION_CONCURRENCY
    maxRequestsPerHost = DEEPSEEK_TRANSLATION_CONCURRENCY
}

internal fun isAsmrOneSiteRequest(host: String, encodedPath: String): Boolean {
    val normalizedHost = host.trim().lowercase()
    return ASMR_ONE_SITE_DOMAINS.any { domain ->
        normalizedHost == domain || normalizedHost.endsWith(".$domain")
    } || encodedPath.startsWith("/api/asmr-one/")
}

internal fun createImageHeadersInterceptor(deviceIdProvider: () -> String): Interceptor = Interceptor { chain ->
    val request = chain.request()
    val host = request.url.host.lowercase()
    val builder = request.newBuilder().header("User-Agent", NetworkHeaders.USER_AGENT)

    if (isEaraBackendHost(host)) {
        builder.header(NetworkHeaders.HEADER_EARA_DEVICE_ID, deviceIdProvider())
    }
    if (host.contains("asmr.one") || host.contains("asmr-100.com") || host.contains("asmr-200.com") || host.contains("asmr-300.com")) {
        builder.header("Origin", "https://www.asmr.one")
        builder.header("Referer", "https://www.asmr.one/")
    } else {
        val headers = JapaneseAsmrAntiHotlink.headersForImageHost(host).ifEmpty {
            DlsiteAntiHotlink.headersForImageUrl(request.url.toString())
        }
        headers.forEach { (key, value) ->
            if (request.header(key) == null) builder.header(key, value)
        }
    }
    chain.proceed(builder.build())
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideGson(): Gson = Gson()

    @Provides
    @Singleton
    fun provideOkHttpClient(
        messageManager: MessageManager,
        trafficStatsInterceptor: TrafficStatsInterceptor,
        deviceIdentityStore: DeviceIdentityStore,
        networkRouteManager: NetworkRouteManager
    ): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            redactHeader("Proxy-Authorization")
            level = HttpLoggingInterceptor.Level.BASIC
        }
        val asmrHeaders = Interceptor { chain ->
            val request = chain.request()
            val host = request.url.host.lowercase()
            val isAsmrOneRequest = isAsmrOneSiteRequest(host, request.url.encodedPath)
            val suppressAutoErrorMessage =
                request.header(NetworkHeaders.HEADER_SILENT_IO_ERROR) == NetworkHeaders.SILENT_IO_ERROR_ON
            
            val builder = request.newBuilder()
                .header("User-Agent", NetworkHeaders.USER_AGENT)

            if (isEaraBackendHost(host)) {
                builder.header(NetworkHeaders.HEADER_EARA_DEVICE_ID, deviceIdentityStore.getOrCreateDeviceId())
            }

            if (suppressAutoErrorMessage) {
                builder.removeHeader(NetworkHeaders.HEADER_SILENT_IO_ERROR)
            }

            if (host.contains("asmr.one")) {
                builder.header("Origin", "https://www.asmr.one")
                builder.header("Referer", "https://www.asmr.one/")
            } else if (host.contains("asmr-100.com") || host.contains("asmr-200.com") || host.contains("asmr-300.com")) {
                builder.header("Origin", "https://www.asmr.one")
                builder.header("Referer", "https://www.asmr.one/")
            } else if (host.contains("dlsite.")) {
                if (request.header("Referer") == null) {
                    builder.header("Referer", "https://www.dlsite.com/")
                }
            } else if (host.contains("byteair.volces.com")) {
                if (request.header("Referer") == null) {
                    builder.header("Referer", "https://www.dlsite.com/")
                }
            }
            JapaneseAsmrAntiHotlink.headersForImageHost(host).forEach { (key, value) ->
                if (request.header(key) == null) builder.header(key, value)
            }
            
            try {
                val response = chain.proceed(builder.build())
                if (!response.isSuccessful && !suppressAutoErrorMessage) {
                    if (isAsmrOneRequest && response.code != 404) {
                        messageManager.showError(ASMR_ONE_SITE_FAILURE_MESSAGE)
                    } else if (response.code in setOf(401, 403, 429, 500, 502, 503, 504)) {
                        val reason = AppErrorMessageFormatter.httpFailureReason(response.code)
                        messageManager.showError(appString(R.string.service_error, networkServiceName(host), reason))
                    }
                }
                response
            } catch (e: IOException) {
                val canceled = runCatching { chain.call().isCanceled() }.getOrDefault(false)
                val canceledByMessage = e.message?.contains("canceled", ignoreCase = true) == true
                if (!suppressAutoErrorMessage && !canceled && !canceledByMessage) {
                    messageManager.showError(
                        if (isAsmrOneRequest) {
                            ASMR_ONE_SITE_FAILURE_MESSAGE
                        } else {
                            appString(
                                R.string.service_error,
                                networkServiceName(host),
                                appString(R.string.ui_network_connection_failed_please_check_the_network)
                            )
                        }
                    )
                }
                throw e
            }
        }
        val client = OkHttpClient.Builder()
            .proxySelector(networkRouteManager.proxySelector)
            .proxyAuthenticator(networkRouteManager.proxyAuthenticator)
            .dns(networkRouteManager.dns)
            .addInterceptor(asmrHeaders)
            .addInterceptor(trafficStatsInterceptor)
            .addInterceptor(logging)
            .build()
        return networkRouteManager.register(client)
    }

    @Provides
    @Singleton
    @Named(DEEPSEEK_HTTP_CLIENT)
    fun provideDeepSeekOkHttpClient(okHttpClient: OkHttpClient): OkHttpClient =
        okHttpClient.newBuilder()
            .dispatcher(createDeepSeekDispatcher())
            .build()

    @Provides
    @Singleton
    @Named("image")
    fun provideImageOkHttpClient(
        trafficStatsInterceptor: TrafficStatsInterceptor,
        deviceIdentityStore: DeviceIdentityStore,
        networkRouteManager: NetworkRouteManager
    ): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            redactHeader("Proxy-Authorization")
            level = HttpLoggingInterceptor.Level.BASIC
        }
        val headers = createImageHeadersInterceptor(deviceIdentityStore::getOrCreateDeviceId)

        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 2
        }

        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .proxySelector(networkRouteManager.proxySelector)
            .proxyAuthenticator(networkRouteManager.proxyAuthenticator)
            .dns(networkRouteManager.dns)
            .addInterceptor(headers)
            .addInterceptor(trafficStatsInterceptor)
            .addInterceptor(logging)
            .build()
        return networkRouteManager.register(client)
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient): Retrofit {
        return Retrofit.Builder()
            .baseUrl(AsmrOneApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    @Provides
    @Singleton
    fun provideAsmrOneApi(retrofit: Retrofit): AsmrOneApi {
        return retrofit.create(AsmrOneApi::class.java)
    }

    @Provides
    @Singleton
    fun provideAsmr200Api(okHttpClient: OkHttpClient): Asmr200Api {
        val retrofit = Retrofit.Builder()
            .baseUrl(Asmr200Api.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        return retrofit.create(Asmr200Api::class.java)
    }

    @Provides
    @Singleton
    fun provideAsmr100Api(okHttpClient: OkHttpClient): Asmr100Api {
        val retrofit = Retrofit.Builder()
            .baseUrl(Asmr100Api.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        return retrofit.create(Asmr100Api::class.java)
    }

    @Provides
    @Singleton
    fun provideAsmr300Api(okHttpClient: OkHttpClient): Asmr300Api {
        val retrofit = Retrofit.Builder()
            .baseUrl(Asmr300Api.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        return retrofit.create(Asmr300Api::class.java)
    }

}
