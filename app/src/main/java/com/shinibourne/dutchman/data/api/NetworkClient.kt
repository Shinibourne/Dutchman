package com.shinibourne.dutchman.data.api

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.shinibourne.dutchman.BuildConfig
import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.asia.AsiaApi
import com.shinibourne.dutchman.data.browse.BrowseApi
import com.shinibourne.dutchman.data.scraper.APIBAY_BASE_URL
import com.shinibourne.dutchman.data.scraper.ApibayApi
import com.shinibourne.dutchman.data.scraper.EztvApi
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

object NetworkClient {

    private const val TMDB_BASE_URL = "https://api.themoviedb.org/3/"
    private const val ADDON_PLACEHOLDER_BASE_URL = "https://torrentio.strem.fun/"

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    private val loggingInterceptor: HttpLoggingInterceptor by lazy {
        HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY else HttpLoggingInterceptor.Level.NONE
        }
    }

    private val tmdbApiKeyInterceptor: Interceptor by lazy {
        Interceptor { chain ->
            val originalRequest = chain.request()
            val originalUrl = originalRequest.url

            val newUrl = originalUrl.newBuilder()
                .addQueryParameter("api_key", BuildConfig.TMDB_API_KEY)
                .build()

            val newRequest = originalRequest.newBuilder()
                .url(newUrl)
                .build()

            chain.proceed(newRequest)
        }
    }

    private val tmdbOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(tmdbApiKeyInterceptor)
            .addInterceptor(loggingInterceptor)
            .build()
    }

    private val addonOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(loggingInterceptor)
            .build()
    }

    private val tmdbRetrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(TMDB_BASE_URL)
            .client(tmdbOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
    }

    val tmdbApi: TmdbApi by lazy { tmdbRetrofit.create(TmdbApi::class.java) }

    val tmdbExtrasApi: TmdbExtrasApi by lazy { tmdbRetrofit.create(TmdbExtrasApi::class.java) }

    val asiaApi: AsiaApi by lazy { tmdbRetrofit.create(AsiaApi::class.java) }

    val browseApi: BrowseApi by lazy { tmdbRetrofit.create(BrowseApi::class.java) }

    val addonApi: AddonApi by lazy {
        Retrofit.Builder()
            .baseUrl(ADDON_PLACEHOLDER_BASE_URL)
            .client(addonOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AddonApi::class.java)
    }

    private val scraperRetrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl("$APIBAY_BASE_URL/") // placeholder; scrapers pass full @Url values
            .client(addonOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
    }

    val apibayApi: ApibayApi by lazy { scraperRetrofit.create(ApibayApi::class.java) }

    val eztvApi: EztvApi by lazy { scraperRetrofit.create(EztvApi::class.java) }
}
