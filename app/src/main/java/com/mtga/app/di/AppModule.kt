package com.mtga.app.di

import com.mtga.app.data.marks.PostMarks
import com.mtga.app.core.link.RedirectResolver
import com.mtga.app.core.debug.LogExporter
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.media.AutoMediaDownloader
import com.mtga.app.core.media.OfflineMedia
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.core.media.MediaSavingNotice
import com.mtga.app.core.media.SaveAttempts
import com.mtga.app.core.media.VideoCache
import com.mtga.app.core.network.ConnectivityMonitor
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.core.network.HttpClientFactory
import com.mtga.app.core.web.ChallengeGateway
import com.mtga.app.core.web.ChallengeSolver
import com.mtga.app.core.web.WebSession
import com.mtga.app.core.link.LinkRouter
import com.mtga.app.data.instances.InstanceDirectory
import com.mtga.app.data.instances.InstancePool
import com.mtga.app.data.instances.InstanceProbe
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.html.HtmlSource
import com.mtga.app.data.html.HtmlTimelineParser
import com.mtga.app.data.instances.InstanceStore
import com.mtga.app.data.repository.FeedRepository
import com.mtga.app.data.repository.SensitiveChecks
import com.mtga.app.data.repository.TimelineRepository
import com.mtga.app.data.rss.RssFeedParser
import com.mtga.app.data.rss.RssSource
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.data.read.FeedPlaces
import com.mtga.app.data.read.ReadMarks
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.SyndicationSource
import com.mtga.app.data.fxtwitter.FxTwitterSource
import com.mtga.app.data.archive.ArchiveSource
import com.mtga.app.core.system.LoadingNotice
import com.mtga.app.data.xcom.XComSource
import com.mtga.app.feature.accounts.AccountsViewModel
import com.mtga.app.feature.post.PostDetailViewModel
import com.mtga.app.feature.search.SearchViewModel
import com.mtga.app.feature.diagnostics.DiagnosticsViewModel
import com.mtga.app.feature.settings.SettingsViewModel
import com.mtga.app.feature.feed.FeedViewModel
import com.mtga.app.feature.media.SavedMediaViewModel
import com.mtga.app.feature.timeline.TimelineViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * Single composition root. Layers get added here as they land:
 * step 3 sources, step 4 database.
 */
val appModule = module {

    single(named("appScope")) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    single { RequestLog() }
    single { RedirectResolver() }
    single { LogExporter(androidContext()) }
    single { HostThrottle() }
    single { WebSession() }
    single { ChallengeSolver(get()) }
    single { HttpClientFactory.create(get()) }
    single { ChallengeGateway(get(), get(), get(), get(), get()) }
    single { ConnectivityMonitor(androidContext()) }
    single { MediaDownloader(androidContext()) }
    single { OfflineMedia(androidContext()) }
    single { ReadMarks(androidContext()) }
    single { FeedPlaces(androidContext().filesDir) }
    single { MutedWordStore(androidContext().filesDir) }
    single { MediaSavingNotice(androidContext(), get(named("appScope"))) }
    // One video cache for the whole app: a SimpleCache must be alone on its folder.
    single { VideoCache(androidContext()) }
    single { AutoMediaDownloader(androidContext(), get(), get(), get(), get(), get(), get(), get(), SaveAttempts.of(androidContext())) }
    single { InstanceStore(androidContext()) }
    single { AccountStore(androidContext()) }
    single { PostMarks(androidContext()) }
    single { HtmlTimelineParser() }
    single { InstanceProbe(get(), get(), get(), get(), get(), get(), get()) }

    single { InstanceDirectory(get(), get()) }
    single { LinkRouter(get()) }

    single {
        InstancePool(
            store = get(),
            probe = get(),
            directory = get(),
            connectivity = get(),
            scope = get(named("appScope"))
        )
    }

    single { RssFeedParser() }
    single { RssSource(get(), get(), get(), get(), get()) }
    single { HtmlSource(get(), get(), get(), get()) }
    single { FeedRepository(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    // Marks read from X's embed: stored posts take them, Liked and Archived lose a post read sensitive (the kit's toggles).
    single {
        val postMarks: PostMarks = get()
        SensitiveChecks(
            ask = SensitiveChecks.fromSyndication(get()),
            settle = get<FeedCache>()::settleMarks,
            forget = { ids ->
                postMarks.marks.value.liked.filter { it.id in ids }.forEach(postMarks::toggleLike)
                postMarks.marks.value.archived.filter { it.id in ids }.forEach(postMarks::toggleArchive)
            },
            file = java.io.File(androidContext().filesDir, "sensitive-marks.json"),
            scope = get(named("appScope"))
        )
    }
    single { FxTwitterSource(get(), get(), get()) }
    single { LoadingNotice(androidContext()) }
    single { ArchiveSource(androidContext(), get(), get(), get(), get()) }
    single {
        val settings: SettingsStore = get()
        FeedCache(androidContext(), get()) { settings.current.keepPostsDays }
    }
    single { SettingsStore(androidContext()) }
    single {
        val settings: SettingsStore = get()
        SyndicationSource(get(), get(), get()) { settings.current.useFxTwitter }
    }
    single { XComSource(get(), get(), get(), get()) }
    single { TimelineRepository(get(), get(), get(), get(), get(), get()) }

    viewModel { DiagnosticsViewModel(get()) }
    viewModel { AccountsViewModel(get(), get(), get()) }
    viewModel { PostDetailViewModel(get(), get(), get(), get(), get(), get()) }
    // The account a search is limited to comes with the screen, or none.
    viewModel { params -> SearchViewModel(get(), get(), params.getOrNull()) }
    viewModel { FeedViewModel(get(), get(), get(), get()) }
    viewModel { TimelineViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get(), androidContext(), get(), get()) }
    viewModel { SavedMediaViewModel(get(), androidApplication()) }
}
