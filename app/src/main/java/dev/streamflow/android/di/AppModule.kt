package dev.streamflow.android.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.data.api.DeArrowService
import dev.streamflow.android.data.api.DubbingApiService
import dev.streamflow.android.data.api.GitHubReleaseService
import dev.streamflow.android.data.api.IpGeolocationService
import dev.streamflow.android.data.api.PipedApiService
import dev.streamflow.android.data.api.ReturnYouTubeDislikeService
import dev.streamflow.android.data.api.SponsorBlockService
import dev.streamflow.android.data.local.StreamFlowDatabase
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.local.dao.DownloadDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.dao.SearchHistoryDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.network.SafeDns
import dev.streamflow.android.data.network.SafeRedirectInterceptor
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.SecureTokenStore
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "streamflow_prefs")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    // ── Hardened OkHttpClient (TLS 1.2+, Anti-SSRF, Safe Redirects, Bounded Timeouts) ──
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .dns(SafeDns)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(SafeRedirectInterceptor())

        if (BuildConfig.DEBUG) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
                redactHeader("Cookie")
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    // ── Piped API (per-request validated absolute URLs via Retrofit @Url) ──
    @Provides
    @Singleton
    @Named("piped")
    fun providePipedRetrofit(baseClient: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://piped.invalid/")
            .client(baseClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun providePipedService(@Named("piped") retrofit: Retrofit): PipedApiService =
        retrofit.create(PipedApiService::class.java)

    // ── Dubbing & Translation API (per-request validated absolute URLs) ──
    @Provides
    @Singleton
    @Named("dubbing")
    fun provideDubbingRetrofit(baseClient: OkHttpClient): Retrofit {
        val dubClient = baseClient.newBuilder()
            .callTimeout(45, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl("https://dubbing.invalid/")
            .client(dubClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    @Provides
    @Singleton
    fun provideDubbingService(@Named("dubbing") retrofit: Retrofit): DubbingApiService =
        retrofit.create(DubbingApiService::class.java)

    // ── SponsorBlock ─────────────────────────────────────────────────────
    @Provides
    @Singleton
    @Named("sponsorblock")
    fun provideSponsorBlockRetrofit(client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://sponsor.ajay.app/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun provideSponsorBlockService(@Named("sponsorblock") retrofit: Retrofit): SponsorBlockService =
        retrofit.create(SponsorBlockService::class.java)

    // ── Return YouTube Dislike ───────────────────────────────────────────
    @Provides
    @Singleton
    @Named("ryd")
    fun provideRydRetrofit(client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://returnyoutubedislikeapi.com/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun provideRydService(@Named("ryd") retrofit: Retrofit): ReturnYouTubeDislikeService =
        retrofit.create(ReturnYouTubeDislikeService::class.java)

    // ── DeArrow ──────────────────────────────────────────────────────────
    @Provides
    @Singleton
    @Named("dearrow")
    fun provideDeArrowRetrofit(client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://dearrow.ajay.app/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun provideDeArrowService(@Named("dearrow") retrofit: Retrofit): DeArrowService =
        retrofit.create(DeArrowService::class.java)

    // ── GitHub Releases (In-App Self-Updater) ────────────────────────────
    @Provides
    @Singleton
    @Named("github")
    fun provideGitHubRetrofit(client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun provideGitHubReleaseService(@Named("github") retrofit: Retrofit): GitHubReleaseService =
        retrofit.create(GitHubReleaseService::class.java)

    // IP-based country lookup is only called after the user enables it.
    @Provides
    @Singleton
    @Named("ip-geolocation")
    fun provideIpGeolocationRetrofit(client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl("https://ipapi.co/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

    @Provides
    @Singleton
    fun provideIpGeolocationService(
        @Named("ip-geolocation") retrofit: Retrofit
    ): IpGeolocationService = retrofit.create(IpGeolocationService::class.java)

    // ── Room DB & DAOs ───────────────────────────────────────────────────
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext ctx: Context): StreamFlowDatabase =
        Room.databaseBuilder(ctx, StreamFlowDatabase::class.java, "streamflow.db")
            .addMigrations(StreamFlowDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides
    fun provideWatchHistoryDao(db: StreamFlowDatabase): WatchHistoryDao =
        db.watchHistoryDao()

    @Provides
    fun provideSubscriptionDao(db: StreamFlowDatabase): SubscriptionDao =
        db.subscriptionDao()

    @Provides
    fun providePlaylistDao(db: StreamFlowDatabase): LocalPlaylistDao =
        db.playlistDao()

    @Provides
    fun provideDownloadDao(db: StreamFlowDatabase): DownloadDao =
        db.downloadDao()

    @Provides
    fun provideSearchHistoryDao(db: StreamFlowDatabase): SearchHistoryDao =
        db.searchHistoryDao()

    @Provides
    fun provideBlockedChannelDao(db: StreamFlowDatabase): BlockedChannelDao =
        db.blockedChannelDao()

    // ── DataStore & PreferencesManager ───────────────────────────────────
    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext ctx: Context): DataStore<Preferences> =
        ctx.dataStore

    @Provides
    @Singleton
    fun providePreferencesManager(
        dataStore: DataStore<Preferences>,
        secureTokenStore: SecureTokenStore
    ): PreferencesManager = PreferencesManager(dataStore, secureTokenStore)

    @Provides
    @Singleton
    fun provideBandwidthMeter(@ApplicationContext ctx: Context): DefaultBandwidthMeter =
        DefaultBandwidthMeter.Builder(ctx).build()

    // ── ExoPlayer (non-singleton; released when PlayerViewModel clears) ──
    @Provides
    fun provideExoPlayer(
        @ApplicationContext ctx: Context,
        bandwidthMeter: DefaultBandwidthMeter
    ): ExoPlayer =
        ExoPlayer.Builder(ctx)
            .setBandwidthMeter(bandwidthMeter)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
}
