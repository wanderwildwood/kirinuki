package com.wanderwildwood.kirinuki.ui

import com.wanderwildwood.kirinuki.archmodel.isAudio
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wanderwildwood.kirinuki.background.runOnceRssSync
import com.wanderwildwood.kirinuki.background.schedulePeriodicOrphanedFilesCleanup
import com.wanderwildwood.kirinuki.base.DIAwareComponentActivity
import com.wanderwildwood.kirinuki.base.diAwareViewModel
import com.wanderwildwood.kirinuki.db.room.ID_UNSET
import com.wanderwildwood.kirinuki.model.opml.exportOpml
import com.wanderwildwood.kirinuki.model.opml.OpmlImportResult
import com.wanderwildwood.kirinuki.model.opml.importOpml
import com.wanderwildwood.kirinuki.archmodel.SettingsStore
import com.wanderwildwood.kirinuki.notifications.NotificationsWorker
import com.wanderwildwood.kirinuki.ui.addfeed.AddFeedScreen
import com.wanderwildwood.kirinuki.ui.addfeed.AddFeedViewModel
import com.wanderwildwood.kirinuki.ui.article.ArticleScreen
import com.wanderwildwood.kirinuki.ui.article.ArticleViewModel
import com.wanderwildwood.kirinuki.ui.articles.ArticleListScreen
import com.wanderwildwood.kirinuki.ui.articles.ArticleListViewModel
import com.wanderwildwood.kirinuki.ui.compose.components.turnPage
import com.wanderwildwood.kirinuki.ui.compose.utils.withAllProviders
import com.wanderwildwood.kirinuki.ui.feeds.FeedsScreen
import com.wanderwildwood.kirinuki.ui.feeds.FeedsViewModel
import com.wanderwildwood.kirinuki.ui.gemini.GeminiPageScreen
import com.wanderwildwood.kirinuki.ui.gemini.GeminiPageViewModel
import com.wanderwildwood.kirinuki.ui.webpage.WebPageScreen
import com.wanderwildwood.kirinuki.ui.webpage.WebPageViewModel
import com.wanderwildwood.kirinuki.ui.settings.SettingsScreen
import com.wanderwildwood.kirinuki.ui.settings.SettingsViewModel
import com.wanderwildwood.kirinuki.ui.settings.ServerSyncScreen
import com.wanderwildwood.kirinuki.ui.settings.ServerSyncViewModel
import kotlinx.coroutines.launch
import org.kodein.di.direct
import org.kodein.di.instance
import com.wanderwildwood.kirinuki.R
import com.wanderwildwood.kirinuki.db.room.FeedDao
import com.wanderwildwood.kirinuki.util.ToastMaker
import java.time.LocalDate

class MainActivity : DIAwareComponentActivity() {
    /**
     * A gemini:// link tapped in another app, waiting to be navigated to once the
     * composition exists. Held rather than acted on, because the intent arrives before
     * there is a nav controller to act with.
     */
    private val pendingCapsule = mutableStateOf<String?>(null)

    /**
     * A web page to read on its own, handed over by Add feed when it was opened from a share.
     * Held the same way as a capsule, for the same reason.
     */
    private val pendingPage = mutableStateOf<String?>(null)

    /**
     * An address another app handed in, shown with an Open button before anything is fetched
     * from it. Kept across a window built again, so the question is still there after a turn.
     */
    private val askAddress = mutableStateOf<HandedAddress?>(null)

    /**
     * Whether a reader is the screen in front, which is the only time the volume keys are
     * ours to take. Set by the composition, because the composition is what knows.
     *
     * It used to ask the repository, which kept an `isArticleOpen` flag in the preferences.
     * Nothing has set that flag since the interface was rebuilt, so it sat at false and the
     * volume keys did nothing at all -- on a reader that says in its own README that they
     * turn the page.
     */
    private val readerOpen = mutableStateOf(false)

    /**
     * Whether the article in front is a podcast episode (it has a sound, so the player is under
     * the text). The volume keys are the listener's there, as the system's: they turn the sound
     * up and down, and only a text article takes them to turn its pages. Set by the article
     * screen's composition, like [readerOpen].
     */
    private val episodeOpen = mutableStateOf(false)

    private val notificationsWorker: NotificationsWorker by instance()
    private val mainActivityViewModel: MainActivityViewModel by instance(arg = this)
    private val settingsStore: SettingsStore by instance()
    private val serverSync: com.wanderwildwood.kirinuki.sync.ServerSync by instance()

    /** Stops listening for Home's account changes; set while the app is in front. */
    private var stopHomeWatch: (() -> Unit)? = null

    /** Turns the screen with the phone, but only while an article or a capsule page is the screen in front. */
    private val turner = TurnWithPhone(this)

    override fun onStart() {
        super.onStart()
        notificationsWorker.runForever()
        // Home's Nextcloud account, when Feeds uses it: asked again on each change notice.
        stopHomeWatch = serverSync.watchHome()
    }

    override fun onStop() {
        stopHomeWatch?.invoke()
        stopHomeWatch = null
        notificationsWorker.stopForever()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        mainActivityViewModel.setResumeTime()
        serverSync.refreshFromHome()
        maybeRequestSync()
        turner.resume()
    }

    override fun onPause() {
        turner.pause()
        super.onPause()
    }

    /**
     * The Kompakt has volume keys and a screen that does not like a finger dragged
     * across it, so they page the article.
     */
    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        if (readerOpen.value && !episodeOpen.value) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    mainActivityViewModel.emitScrollCommand(ScrollDirection.UP)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    mainActivityViewModel.emitScrollCommand(ScrollDirection.DOWN)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * The release of the same key, taken as well.
     *
     * Only the press turns a page, but a volume key that is not answered on the way up is
     * still the system's, and it puts the volume panel over the page that was just turned --
     * a second full repaint of an E Ink screen to say something nobody asked about.
     */
    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        if (readerOpen.value && !episodeOpen.value &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun maybeRequestSync() =
        lifecycleScope.launch {
            if (mainActivityViewModel.shouldSyncOnResume) {
                if (mainActivityViewModel.isOkToSyncAutomatically()) {
                    runOnceRssSync(di = di, forceNetwork = false, triggeredByUser = false)
                }
            }
        }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /**
     * A capsule or page address from [intent] is asked about first, unless it is Add feed's
     * own hand-over, which was asked about there already.
     */
    private fun receive(intent: Intent?) {
        val handed =
            capsuleFrom(intent)?.let { HandedAddress(it, page = false) }
                ?: pageFrom(intent)?.let { HandedAddress(it, page = true) }
                ?: return
        if (HandOver.isOurs(intent)) open(handed) else askAddress.value = handed
    }

    private fun open(handed: HandedAddress) {
        if (handed.page) pendingPage.value = handed.address else pendingCapsule.value = handed.address
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        askAddress.value?.let {
            outState.putString(STATE_ASK_ADDRESS, it.address)
            outState.putBoolean(STATE_ASK_PAGE, it.page)
        }
    }

    /**
     * Only http and https, and only with this app's own extra: nothing else on the phone sends
     * a web address here (the manifest offers none), and a bare view of one is not a request
     * to read it.
     */
    private fun pageFrom(intent: Intent?): String? =
        intent
            ?.takeIf { it.action == Intent.ACTION_VIEW && it.getBooleanExtra(EXTRA_READ_PAGE, false) }
            ?.data
            ?.takeIf { it.scheme in setOf("http", "https") }
            ?.toString()

    private fun capsuleFrom(intent: Intent?): String? =
        intent
            ?.takeIf { it.action == Intent.ACTION_VIEW }
            ?.data
            ?.takeIf { it.scheme in setOf("gemini", "gopher", "spartan") }
            ?.toString()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // A window built again keeps its screens and its question; only a fresh start reads the
        // intent, or a turn would ask, or open, the same address a second time.
        if (savedInstanceState == null) {
            receive(intent)
        } else {
            askAddress.value =
                savedInstanceState.getString(STATE_ASK_ADDRESS)?.let {
                    HandedAddress(it, page = savedInstanceState.getBoolean(STATE_ASK_PAGE))
                }
        }

        // Until the screen in front is known, stay as the window came up, so a window built again
        // after a turn does not turn back and forth.
        turner.set(on = settingsStore.turnWithPhone.value, held = true)

        mainActivityViewModel.ensurePeriodicSyncConfigured()
        schedulePeriodicOrphanedFilesCleanup(di)

        enableEdgeToEdgeDarkIcons()

        setContent {
            withAllProviders {
                AppContent()
            }
        }
    }

    @Composable
    fun AppContent() {
        val navController = rememberNavController()
        val articleListState = rememberLazyListState()

        val turnWithPhone by settingsStore.turnWithPhone.collectAsStateWithLifecycle()
        val backStack by navController.currentBackStackEntryAsState()
        LaunchedEffect(backStack, turnWithPhone) {
            // Nothing is known until the first screen is up; leave the window as it is until then.
            val route = backStack?.destination?.route ?: return@LaunchedEffect
            turner.set(
                on =
                    turnWithPhone &&
                        (route == Route.ARTICLE || route == Route.GEMINI_ROUTE || route == Route.WEB_PAGE_ROUTE),
            )
        }

        // Whichever reader is on screen puts its list here while it is, and the volume keys
        // page that one. A capsule page keeps its own list rather than sharing this one, so
        // that going back lands where you left off rather than at the top.
        val readerState = remember { mutableStateOf<LazyListState?>(null) }
        val reader by readerState
        LaunchedEffect(reader) {
            readerOpen.value = reader != null
            val list = reader ?: return@LaunchedEffect
            mainActivityViewModel.scrollCommand.collect { list.turnPage(it) }
        }

        val capsule by pendingCapsule
        LaunchedEffect(capsule) {
            capsule?.let {
                pendingCapsule.value = null
                navController.navigate(Route.gemini(it))
            }
        }

        val page by pendingPage
        LaunchedEffect(page) {
            page?.let {
                pendingPage.value = null
                navController.navigate(Route.webPage(it))
            }
        }

        val asking by askAddress
        asking?.let { handed ->
            HandedInAddressDialog(
                address = handed.address,
                onOpen = {
                    askAddress.value = null
                    open(handed)
                },
                onDismiss = { askAddress.value = null },
            )
        }

        // What an import did stays up until closed: what was added, what was already here, what
        // could not be used and why, and whether the new feeds wait for Wi-Fi.
        var importResult by remember { mutableStateOf<OpmlImportResult?>(null) }
        importResult?.let { result ->
            OpmlImportResultDialog(result = result, onDismiss = { importResult = null })
        }
        val importLauncher =
            rememberLauncherForActivityResult(FilesOpenDocument(writable = false)) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                lifecycleScope.launch {
                    importResult = importOpml(di, uri)
                }
            }
        val exportLauncher =
            rememberLauncherForActivityResult(
                FilesCreateDocument("text/opml"),
            ) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                lifecycleScope.launch {
                    if (exportOpml(di, uri).isRight()) {
                        val count = di.direct.instance<FeedDao>().getFeedsOrderedByUrl().size
                        di.direct.instance<ToastMaker>()
                            .makeToast(getString(R.string.opml_exported_count, count))
                    }
                }
            }

        // ⚠ Every view model here is taken from its own NavBackStackEntry rather than
        // from the activity. Scoped to the activity they share one SavedStateRegistry,
        // and returning to a destination registers the same key twice --
        // "SavedStateProvider with the given key is already registered" -- which is a
        // crash on the second visit, not the first, so it survives a quick look.
        NavHost(navController, startDestination = Route.FEEDS) {
            composable(Route.FEEDS) { entry ->
                val viewModel: FeedsViewModel = entry.diAwareViewModel()
                FeedsScreen(
                    onOpenFeed = { navController.navigate(Route.ARTICLES) },
                    onOpenEpisode = { navController.navigate(Route.ARTICLE) },
                    onAddFeed = { navController.navigate(Route.addFeed("")) },
                    onEditFeed = { navController.navigate(Route.editFeed(it)) },
                    onSettings = { navController.navigate(Route.SETTINGS) },
                    viewModel = viewModel,
                )
            }
            composable(Route.ARTICLES) { entry ->
                val viewModel: ArticleListViewModel = entry.diAwareViewModel()
                ArticleListScreen(
                    onOpenArticle = { navController.navigate(Route.ARTICLE) },
                    onBack = { navController.popBackStack() },
                    viewModel = viewModel,
                )
            }
            composable(Route.ARTICLE) { entry ->
                val viewModel: ArticleViewModel = entry.diAwareViewModel()
                // An episode's volume keys are the system's, so the sound can be turned up.
                val openArticle by viewModel.article.collectAsStateWithLifecycle()
                val isEpisode = openArticle?.enclosure?.isAudio == true
                DisposableEffect(isEpisode) {
                    episodeOpen.value = isEpisode
                    onDispose { episodeOpen.value = false }
                }
                // This screen's list is the one the volume keys page while it is up. The
                // identity check on the way out is for going from one capsule to the next:
                // the screen arriving may take the keys before the screen leaving gives
                // them back, and the one that left would take them from the one in front.
                DisposableEffect(articleListState) {
                    readerState.value = articleListState
                    onDispose {
                        if (readerState.value === articleListState) readerState.value = null
                    }
                }
                ArticleScreen(
                    onBack = { navController.popBackStack() },
                    onFollowGemini = { navController.navigate(Route.gemini(it)) },
                    viewModel = viewModel,
                    listState = articleListState,
                )
            }
            composable(Route.SETTINGS) { entry ->
                val viewModel: SettingsViewModel = entry.diAwareViewModel()
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onImportOpml = { importLauncher.launch(arrayOf("*/*")) },
                    onExportOpml = { exportLauncher.launch("kirinuki-${LocalDate.now()}.opml") },
                    onServerSync = { navController.navigate(Route.SERVER_SYNC) },
                    viewModel = viewModel,
                )
            }
            composable(Route.SERVER_SYNC) { entry ->
                val viewModel: ServerSyncViewModel = entry.diAwareViewModel()
                ServerSyncScreen(
                    onBack = { navController.popBackStack() },
                    viewModel = viewModel,
                )
            }
            composable(
                Route.GEMINI_ROUTE,
                arguments = listOf(navArgument(Route.GEMINI_ARG) { type = NavType.StringType }),
            ) { entry ->
                val viewModel: GeminiPageViewModel = entry.diAwareViewModel()
                val capsuleListState = rememberLazyListState()
                DisposableEffect(capsuleListState) {
                    readerState.value = capsuleListState
                    onDispose {
                        if (readerState.value === capsuleListState) readerState.value = null
                    }
                }
                GeminiPageScreen(
                    url = entry.arguments?.getString(Route.GEMINI_ARG).orEmpty(),
                    onBack = { navController.popBackStack() },
                    onFollow = { navController.navigate(Route.gemini(it)) },
                    onSubscribe = { navController.navigate(Route.addFeed(it)) },
                    viewModel = viewModel,
                    listState = capsuleListState,
                )
            }
            composable(
                Route.WEB_PAGE_ROUTE,
                arguments = listOf(navArgument(Route.WEB_PAGE_ARG) { type = NavType.StringType }),
            ) { entry ->
                val viewModel: WebPageViewModel = entry.diAwareViewModel()
                val pageListState = rememberLazyListState()
                DisposableEffect(pageListState) {
                    readerState.value = pageListState
                    onDispose {
                        if (readerState.value === pageListState) readerState.value = null
                    }
                }
                WebPageScreen(
                    url = entry.arguments?.getString(Route.WEB_PAGE_ARG).orEmpty(),
                    onBack = { navController.popBackStack() },
                    onFollowCapsule = { navController.navigate(Route.gemini(it)) },
                    onFollowPage = { navController.navigate(Route.webPage(it)) },
                    viewModel = viewModel,
                    listState = pageListState,
                )
            }
            composable(
                Route.ADD_FEED_ROUTE,
                arguments =
                    listOf(
                        navArgument(Route.ADD_FEED_ARG) {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                        navArgument(Route.ADD_FEED_FEED_ARG) {
                            type = NavType.LongType
                            defaultValue = ID_UNSET
                        },
                    ),
            ) { entry ->
                val viewModel: AddFeedViewModel = entry.diAwareViewModel()
                AddFeedScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                    onRead = { navController.navigate(Route.gemini(it)) },
                    onReadPage = { navController.navigate(Route.webPage(it)) },
                    viewModel = viewModel,
                    initialUrl = entry.arguments?.getString(Route.ADD_FEED_ARG).orEmpty(),
                    feedId = entry.arguments?.getLong(Route.ADD_FEED_FEED_ARG) ?: ID_UNSET,
                )
            }
        }
    }
}

/** An address handed in by another app, and whether it is a web page rather than a capsule. */
data class HandedAddress(val address: String, val page: Boolean)

private const val STATE_ASK_ADDRESS = "ask_address"
private const val STATE_ASK_PAGE = "ask_page"

/** Set by Add feed on the intent that asks the app to read one web page on its own. */
const val EXTRA_READ_PAGE = "com.wanderwildwood.kirinuki.READ_PAGE"
