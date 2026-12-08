package com.example.data.remote

import com.example.BuildConfig
import com.example.data.preferences.StudioPreferences
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Dynamic Retrofit client supporting live base-URL and Bearer token updates from Studio Settings
 * without restarting the application.
 */
class RetrofitClientProvider {
    private val baseUrlRef = AtomicReference("http://10.0.2.2:8080/")
    private val authTokenRef = AtomicReference("")

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun updateEndpoint(baseUrl: String, token: String) {
        baseUrlRef.set(StudioPreferences.normalizeBaseUrl(baseUrl))
        authTokenRef.set(token.trim())
    }

    fun currentBaseUrl(): String = baseUrlRef.get()

    private val dynamicHostInterceptor = Interceptor { chain ->
        val originalRequest = chain.request()
        val configuredUrl = baseUrlRef.get().toHttpUrlOrNull()
        val requestBuilder = originalRequest.newBuilder()

        // Rewrite host/scheme/port only for placeholder requests (not absolute @Url downloads)
        if (configuredUrl != null && originalRequest.url.host == PLACEHOLDER_HOST) {
            val newUrl = originalRequest.url.newBuilder()
                .scheme(configuredUrl.scheme)
                .host(configuredUrl.host)
                .port(configuredUrl.port)
                .build()
            requestBuilder.url(newUrl)
        }

        val token = authTokenRef.get()
        if (token.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $token")
        }
        requestBuilder.header("X-Client", "OpenReel-Android/${BuildConfig.VERSION_NAME}")

        chain.proceed(requestBuilder.build())
    }

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) {
            HttpLoggingInterceptor.Level.BASIC
        } else {
            HttpLoggingInterceptor.Level.NONE
        }
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(dynamicHostInterceptor)
        .addInterceptor(loggingInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val apiService: RenderApiService = Retrofit.Builder()
        .baseUrl("http://$PLACEHOLDER_HOST/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(RenderApiService::class.java)

    companion object {
        private const val PLACEHOLDER_HOST = "openreel.local.invalid"
    }
}
