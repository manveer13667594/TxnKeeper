package com.manu.txnkeeper

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.ui.draw.blur
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.room.withTransaction
import com.manu.txnkeeper.ads.AdFreePass
import com.manu.txnkeeper.ads.Ads
import com.manu.txnkeeper.ads.rememberSavedAdHolder
import com.manu.txnkeeper.data.local.AccountEntity
import com.manu.txnkeeper.data.local.AccountSummary
import com.manu.txnkeeper.data.local.DEFAULT_ACCOUNT_NAME
import com.manu.txnkeeper.data.local.DatabaseModule
import com.manu.txnkeeper.data.local.TagEntity
import com.manu.txnkeeper.data.local.TransactionEntity
import com.manu.txnkeeper.data.local.TransactionTagCrossRef
import com.manu.txnkeeper.data.local.insertWithTags
import com.manu.txnkeeper.widget.WidgetActions
import com.manu.manudesignsystem.theme.ManuDesignSystemTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.manu.manudesignsystem.components.ManuFab
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import com.manu.manudesignsystem.components.ManuScaffold
import androidx.compose.ui.unit.dp
import com.manu.manudesignsystem.components.ManuSnackbar
import com.manu.manudesignsystem.components.ManuSnackbarType

// Scrims behind the navigation bar (same values the Android templates use)
private val LightScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    // Image shared into the app from the gallery / a payment app
    private var sharedUri by mutableStateOf<Uri?>(null)

    // Button tapped on the home screen widget (+ or mic), until the app has acted on it
    private var widgetAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShareIntent(intent)
        // Only on a fresh launch, so rotating the phone does not repeat it
        if (savedInstanceState == null) {
            widgetAction = widgetActionOf(intent)
            recordQuickTap(intent)
        }
        val settings = AppSettings(this)
        // Known before the first frame, so the ad space is there (or not) from the start
        AdFreePass.init(this)
        // The voice model downloads by itself; does nothing if it is already on the phone
        VoiceModelDownloader.start(this)
        // Debug builds only: on-device reading model, compared with the normal parsers (does nothing in release)
        SmartExtractor.init(this, settings.smartExtraction, settings.fillFormWithModel)
        setContent {
            // Light / dark comes from Settings; "System default" follows the phone
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Keep the status bar and navigation bar icons readable in the chosen theme
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LightScrim, DarkScrim) { darkTheme }
                )
                onDispose {}
            }

            ManuDesignSystemTheme(darkTheme = darkTheme) {
                TxnkeeperApp(
                    settings = settings,
                    sharedImageUri = sharedUri,
                    onSharedImageHandled = { sharedUri = null },
                    widgetAction = widgetAction,
                    onWidgetActionHandled = { widgetAction = null }
                )
            }
        }
    }

    // The app was opened or came back: has the ad-free time run out?
    override fun onStart() {
        super.onStart()
        AdFreePass.refresh()
        Ads.onAppStart()
    }

    // Called when the app is already open and another image is shared to it, or a widget button is tapped
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
        widgetAction = widgetActionOf(intent)
        recordQuickTap(intent)
    }

    // A tap on the Add / Voice / Scan widget: remember which button it was, so the widget highlights it
    private fun recordQuickTap(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != WidgetActions.SCHEME || data.host != WidgetActions.SOURCE_QUICK) return
        val action = widgetActionOf(intent) ?: return
        AppSettings(this).markQuickAction(action)
    }

    private fun widgetActionOf(intent: Intent?): String? =
        intent?.action?.takeIf {
            it == WidgetActions.ADD_TRANSACTION || it == WidgetActions.VOICE_ENTRY ||
                    it == WidgetActions.OPEN_CAMERA || it == WidgetActions.OPEN_SEARCH
        }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            sharedUri = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        }
    }
}

/**
 * The app has one home screen (the transactions list). On top of it, when needed:
 *   - the "Add transaction" page (the + button, or after scanning a receipt)
 *   - the camera (the camera icon, or swipe from left to right)
 *   - voice entry (swipe from right to left): its own page with the mic button, then the Add page opens filled in
 *   - the Settings page (from the three-dot menu), and the Accounts page (from Settings)
 *   - the Help and About pages (from the three-dot menu)
 */
@PreviewScreenSizes
@Composable
fun TxnkeeperApp(
    settings: AppSettings = rememberAppSettings(),
    sharedImageUri: Uri? = null,
    onSharedImageHandled: () -> Unit = {},
    widgetAction: String? = null,
    onWidgetActionHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val database = remember { DatabaseModule.provideDatabase(context) }
    val dao = remember { database.transactionDao() }
    val scope = rememberCoroutineScope()

    // A tag that exists twice ("Fuel" and "⛽ Fuel") is merged into one; nothing happens when there are none
    LaunchedEffect(database) {
        withContext(Dispatchers.IO) { runCatching { mergeDuplicateTags(database) } }
    }

    // Accounts with their balances (updates by itself when anything changes)
    val accounts by remember { dao.observeAccounts() }.collectAsState(initial = emptyList<AccountSummary>())
    // Which account the list shows: null = all accounts
    var accountFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAccounts by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // Which page Settings opens on: its list, or one of the pages the ⋮ menu goes to directly
    var settingsStart by remember { mutableStateOf(SettingsStart.LIST) }
    var showHelp by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    // Where the profile card was when it was tapped (the Profile page grows out of it), and a counter
    // that makes the ⋮ menu open again when the Profile page is closed
    var profileOrigin by remember { mutableStateOf(androidx.compose.ui.unit.IntRect.Zero) }
    var menuReopenSignal by remember { mutableStateOf(0) }
    // The Profile page was opened with the card's pencil: it should ask for the name
    var profileEditName by remember { mutableStateOf(false) }
    fun closeProfile() {
        showProfile = false
        profileEditName = false
        menuReopenSignal++
    }
    // true while the home screen's ⋮ menu is open: the screen dims and its ads are hidden
    var homeMenuOpen by remember { mutableStateOf(false) }
    // true when a page was opened from the home ⋮ menu: closing it brings the dimmed menu back
    var reopenMenuOnClose by remember { mutableStateOf(false) }
    val menuPageOpen = showSettings || showHelp || showAbout || showAccounts
    LaunchedEffect(menuPageOpen) {
        if (!menuPageOpen && reopenMenuOnClose) {
            reopenMenuOnClose = false
            menuReopenSignal++
        }
    }
    // The stats chart: what it plots (null = closed), kept after closing so it can slide out
    // Saved, so rotating the phone keeps the Stats page open
    var statsRequest by rememberSaveable(stateSaver = StatsRequestSaver) {
        mutableStateOf(StatsRequest(TxnFilters(), "", null))
    }
    var showStats by rememberSaveable { mutableStateOf(false) }
    // The screen shown after saving (SavedScreen.kt). What it shows is kept while it fades away.
    var savedSummary by remember { mutableStateOf<SavedSummary?>(null) }
    var showSaved by remember { mutableStateOf(false) }
    val savedAd = rememberSavedAdHolder()

    // The app's history (ActivityLog.kt): first open, updates with their versions. On the first run of this
    // version it also takes, once, the days that already have transactions, so the streak keeps going.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            ActivityLog.recordLaunch(context)
            ActivityLog.recordOpenDay(context)
            val offset = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
            runCatching { ActivityLog.seedOnce(context, dao.activeDays(offset)) }
        }
    }
    // Every time the app comes to the front (also after being left open overnight), today is noted as a day used
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                scope.launch(Dispatchers.IO) { ActivityLog.recordOpenDay(context) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Safety net: there is always at least one account (the database adds it, this covers odd cases)
    LaunchedEffect(Unit) {
        safeWrite(context, null) {
            if (dao.accountCount() == 0) dao.insertAccount(AccountEntity(name = DEFAULT_ACCOUNT_NAME, currency = Currencies.appDefault()))
        }
    }
    // Housekeeping: delete image files that no transaction uses. Only files a day old or more, so an
    // image in a form that is still open is never touched.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                ReceiptStore.deleteUnused(context, dao.allImageFiles().toSet(), minAgeMs = 24L * 60 * 60 * 1000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing depends on this, try again next time the app opens
            }
        }
    }
    // The chosen account was deleted: go back to "all accounts"
    LaunchedEffect(accounts) {
        if (accountFilter != null && accounts.isNotEmpty() && accounts.none { it.id == accountFilter }) {
            accountFilter = null
        }
    }
    val focusManager = LocalFocusManager.current
    // Message shown by the design system's snackbar (null = hidden)
    var snackbarMessage by remember { mutableStateOf<String?>(null) }

    // The form and the open Add page survive a screen rotation, nothing else
    val form = rememberSaveable(saver = TxnFormState.Saver) { TxnFormState() }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    // Entries saved with "Save & next" since the Add page was opened: "Save & exit" shows them all
    val savedInThisGo = rememberSaveable(saver = JustSavedSaver) { mutableStateListOf<JustSaved>() }

    // Settings > Defaults: what a blank form starts with. Read here (not inside the effect) so this
    // recomposes when a default changes, and the form is told right after.
    val defaultType = settings.defaultType
    val defaultPayment = settings.defaultPayment
    SideEffect {
        form.defaultType = defaultType
        form.defaultPayment = defaultPayment
    }

    // The account a new entry starts in: the one you are looking at, else your default account
    // (if it still exists), else the one used last.
    fun startingAccountId(): Long =
        accountFilter ?: settings.validDefaultAccountId(accounts.map { it.id }) ?: form.accountId

    var fabVisible by remember { mutableStateOf(true) }
    // Which of the camera / + / mic buttons is in focus (the + whenever you are on the home screen)
    var dockFocus by remember { mutableStateOf(DOCK_ADD) }
    // A swipe from the home screen in progress (-1..1, positive = towards the camera, negative = towards voice
    // entry): the page follows the finger, and the dock's bubble moves with it. 0 = no swipe.
    var peek by remember { mutableStateOf(0f) }
    // true while a finished swipe hands over to the real page, which then opens without its own animation
    var instantOpen by remember { mutableStateOf(false) }
    // true when the phone's camera was opened by a swipe: the swipe page (it looks like a camera) stays on
    // screen until the phone's camera is up and again until it comes back, so nothing flashes in between
    var cameraFromSwipe by remember { mutableStateOf(false) }
    // Where the + button is, so the list can keep its ads out from under it
    var fabBounds by remember { mutableStateOf<Rect?>(null) }
    // true while transactions are selected in the list: the + button and the swipe shortcuts step aside
    var selecting by remember { mutableStateOf(false) }
    // Tags for the chips on the Add page
    val tags by remember { dao.observeTags() }.collectAsState(initial = emptyList<TagEntity>())
    // Every tag has an emoji. Tags made before emojis existed (or typed without one) get one here; the
    // list updates by itself afterwards, so this runs once and then finds nothing left to change.
    LaunchedEffect(tags) {
        val fixed = tags.map { it to withTagEmoji(it.name, MAX_TAG_NAME) }.filter { (tag, name) -> name != tag.name }
        if (fixed.isNotEmpty()) {
            safeWrite(context, null) { fixed.forEach { (tag, name) -> dao.updateTag(tag.copy(name = name)) } }
        }
    }
    var showCamera by remember { mutableStateOf(false) }
    var showVoice by remember { mutableStateOf(false) }
    // The widget's search icon: the list opens its search box (and clears this again)
    var searchRequested by remember { mutableStateOf(false) }
    // Text recognition runs here, after the camera has closed
    val ocr = rememberOcrController()

    // A copy of the scanned / picked photo is saved (shrunk) while its text is being read. It goes into the
    // form when text was found, and is deleted when not.
    var scanImage by remember { mutableStateOf<Deferred<String?>?>(null) }

    fun startScan(uri: Uri) {
        val previous = scanImage
        scanImage = scope.async { ReceiptStore.saveFromUri(context, uri) }
        if (previous != null) scope.launch { ReceiptStore.delete(context, previous.await()) }
        ocr.run(uri)
    }

    /** Nothing usable was found in the photo: its saved copy is not needed. */
    fun dropScanImage() {
        val pending = scanImage ?: return
        scanImage = null
        scope.launch { ReceiptStore.delete(context, pending.await()) }
    }

    // An image shared into the app: make sure the camera is closed, then read it
    LaunchedEffect(sharedImageUri) {
        sharedImageUri?.let {
            showCamera = false
            showSaved = false
            startScan(it)
            onSharedImageHandled()
        }
    }

    // Debug builds only: opens the file of scan / voice samples (does nothing in release)
    LaunchedEffect(Unit) { DebugDataLog.attach(context) }

    // A finished scan fills the Add page right away; what was detected is shown above the fields
    // This listens with snapshotFlow instead of keying the effect on ocr.outcome: clearing the outcome
    // below used to restart the effect and cancel it in the middle of the duplicate check, so
    // sometimes nothing was shown at all (no form, no message).
    // Debug builds only: a scan waits here while "Review on image" is open
    var reviewing by remember { mutableStateOf<OcrOutcome?>(null) }
    suspend fun handleOutcome(outcome: OcrOutcome) {
        when {
            outcome.text.isBlank() -> {
                dropScanImage()
                Toast.makeText(context, "No text found in this image.", Toast.LENGTH_SHORT).show()
            }

            outcome.parsed.isEmpty && outcome.suggestions.isEmpty() -> {
                dropScanImage()
                Toast.makeText(context, "Text detected, but no transaction details found.", Toast.LENGTH_LONG).show()
            }

            else -> {
                var message = if (outcome.parsed.isEmpty) {
                    "Couldn't tell what this is. Tap a suggestion or type a title."
                } else {
                    "Data detected: ${ocrDetectedLine(outcome.parsed, Currencies.clean(accounts.firstOrNull { it.id == (if (form.isBlank) startingAccountId() else form.accountId) }?.currency))}. Check the form, then save."
                }
                // Warn before saving if the same reference number is already in the list
                val ref = outcome.parsed.description?.removePrefix("Ref: ")?.trim()
                if (!ref.isNullOrEmpty()) {
                    dao.findByReference(ref)?.let { d ->
                        message += "\n\nPossible duplicate: you already saved \"${d.title}\" " +
                                "(${formatMoney(d.amountPaise, Currencies.clean(accounts.firstOrNull { it.id == d.accountId }?.currency))}, ${formatDateLong(d.dateTime)}) " +
                                "with the same reference number."
                    }
                }
                // A blank form starts from your defaults; the scan then fills what it found
                if (form.isBlank) {
                    form.useDefaults()
                    form.accountId = startingAccountId()
                }
                // The photo goes along with the form; "Include image" starts as set in Settings
                val pending = scanImage
                scanImage = null
                val savedImage = pending?.await()
                if (savedImage != null) {
                    val old = form.imageFile
                    form.imageFile = savedImage
                    form.includeImage = settings.includeImageByDefault
                    if (old != null) ReceiptStore.delete(context, old)
                }
                // "Fill from image" starts as set in Settings; when off, the image is only attached
                form.scanned = outcome.parsed
                form.fillFromImage = settings.fillFromImageByDefault
                if (form.fillFromImage) {
                    form.fill(outcome.parsed, message = message)
                    form.titleSuggestions = outcome.suggestions
                } else {
                    form.notice = "Image attached. Tick “Fill from image” to read it into the form."
                }
                showAdd = true
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { ocr.outcome }.collect { outcome ->
            if (outcome == null) return@collect
            ocr.outcome = null
            if (DebugMode.on && settings.reviewOnImage && outcome.review != null && outcome.text.isNotBlank()) {
                reviewing = outcome
            } else {
                handleOutcome(outcome)
            }
        }
    }

    // The tutorial: its current step, and where the things it points at are (Tour.kt)
    val tourTargets = rememberSaveable(saver = TourTargets.Saver) { TourTargets() }
    SideEffect {
        tourTargets.active = settings.tourPending
        tourTargets.onFinish = {
            tourTargets.active = false
            settings.finishTour()
        }
    }
    // The user tried search and has now closed the box again: the tour can carry on
    LaunchedEffect(tourTargets.waitingForSearch) {
        if (tourTargets.waitingForSearch) {
            snapshotFlow { tourTargets.searchOpen }.first { it }
            snapshotFlow { tourTargets.searchOpen }.first { !it }
            tourTargets.waitingForSearch = false
        }
    }
    // Last photo taken in the app; use this later to attach a photo to a transaction
    var lastPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    // The phone's own camera app (steadier: its autofocus and stabilisation are tuned for the phone).
    // The photo goes into a file in the cache "shared" folder, which the FileProvider may hand to it.
    var systemShotPath by rememberSaveable { mutableStateOf<String?>(null) }
    val takeSystemPhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = systemShotPath
        systemShotPath = null
        // Back from the phone's camera, photo taken or not: the + is in focus again. (When a photo was
        // taken the Add page opens next and does the same once it closes.) Without this the bubble
        // stayed on the camera button after cancelling, because no screen of ours had opened or closed.
        dockFocus = DOCK_ADD
        peek = 0f
        cameraFromSwipe = false
        if (path != null) {
            val file = java.io.File(path)
            if (ok && file.length() > 0) startScan(Uri.fromFile(file)) else file.delete()
        }
    }

    fun launchSystemCamera() {
        val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
        // Photos from earlier scans (an hour or older) are no longer needed
        dir.listFiles { f -> f.name.startsWith("scan_") && System.currentTimeMillis() - f.lastModified() > 3_600_000L }
            ?.forEach { it.delete() }
        val file = java.io.File(dir, "scan_${System.currentTimeMillis()}.jpg")
        systemShotPath = file.path
        try {
            // The phone's camera slides in from the left, like our own camera does (res/anim/camera_*)
            // After a swipe the swipe page already shows the camera, so the phone's camera just fades in over it.
            val slideFromLeft = if (cameraFromSwipe) {
                androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(context, android.R.anim.fade_in, android.R.anim.fade_out)
            } else {
                androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
                    context, R.anim.camera_enter_from_left, R.anim.camera_exit_to_right
                )
            }
            takeSystemPhoto.launch(
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file),
                slideFromLeft
            )
        } catch (e: Exception) {
            systemShotPath = null
            dockFocus = DOCK_ADD
            peek = 0f
            cameraFromSwipe = false
            showCamera = true   // no camera app answered: use the in-app camera
        }
    }

    // The app lists the camera permission, so Android refuses to start the camera app until it is granted
    val askCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSystemCamera() else {
            peek = 0f
            cameraFromSwipe = false
            showCamera = true   // the in-app screen explains the missing permission
        }
    }

    fun openCamera() {
        tourTargets.tried(TourTarget.SCAN)
        dockFocus = DOCK_CAMERA
        focusManager.clearFocus()
        if (!settings.useSystemCamera) {
            showCamera = true
        } else if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            launchSystemCamera()
        } else {
            askCameraPermission.launch(android.Manifest.permission.CAMERA)
        }
    }

    fun openVoice() {
        tourTargets.tried(TourTarget.VOICE)
        dockFocus = DOCK_VOICE
        focusManager.clearFocus()
        showVoice = true
    }

    // Home screen widget: + opens the Add page (same as the + button), the mic opens voice entry,
    // the camera opens the receipt scanner
    LaunchedEffect(widgetAction) {
        val action = widgetAction ?: return@LaunchedEffect
        // Close anything else that is open on top of the list
        reopenMenuOnClose = false
        showCamera = false
        showSettings = false
        showAccounts = false
        showHelp = false
        showAbout = false
        showProfile = false
        showStats = false
        showSaved = false
        when (action) {
            WidgetActions.ADD_TRANSACTION -> {
                showVoice = false
                if (form.isBlank) form.useDefaults()
                form.accountId = startingAccountId()
                showAdd = true
            }
            WidgetActions.VOICE_ENTRY -> openVoice()
            WidgetActions.OPEN_SEARCH -> {
                showVoice = false
                searchRequested = true
            }
            WidgetActions.OPEN_CAMERA -> {
                showVoice = false
                openCamera()
            }
        }
        onWidgetActionHandled()
    }

    // Leaving the Add page (back arrow, system back, swipe) clears what was typed, so the next
    // "Add transaction" starts empty. The short wait lets the page finish sliding away first.
    LaunchedEffect(showAdd) {
        if (!showAdd) {
            // The next visit to the Add page starts a new list (Save & exit has taken its copy already)
            savedInThisGo.clear()
            delay(500)
            // Closed without saving: the image waiting in the form is not needed
            form.imageFile?.let { ReceiptStore.delete(context, it) }
            val account = form.accountId
            form.reset()
            form.accountId = account
        }
    }

    // Back from the Add page or the Accounts page returns to the list (the camera has its own back handling)
    BackHandler(enabled = showAdd) {
        focusManager.clearFocus()
        showAdd = false
    }
    BackHandler(enabled = showStats) { showStats = false }
    // Registered before Settings/Help/About, so those (opened over the Profile page) close first
    BackHandler(enabled = showProfile) { closeProfile() }
    BackHandler(enabled = showSettings) { showSettings = false }
    BackHandler(enabled = showHelp) { showHelp = false }
    BackHandler(enabled = showAbout) { showAbout = false }
    // Declared after Settings, so Back closes Accounts first when it was opened from Settings
    BackHandler(enabled = showAccounts) { showAccounts = false }
    BackHandler(enabled = showSaved) { showSaved = false }

    // The + button, and "Add more" after saving
    // Back on the home screen: the + is in focus again
    LaunchedEffect(showAdd, showCamera, showVoice) {
        if (!showAdd && !showCamera && !showVoice) dockFocus = DOCK_ADD
    }

    fun openAddPage() {
        // A blank form starts from your defaults (Settings > Defaults)
        if (form.isBlank) form.useDefaults()
        form.accountId = startingAccountId()
        showAdd = true
    }

    // After new transactions were saved from the Add page.
    // During the tutorial, or when "Saved screen" is switched off in Settings, there is only the short message.
    fun showSavedScreen(saved: List<JustSaved>) {
        if (settings.tourPending || !settings.showSavedScreen) {
            snackbarMessage = if (saved.size == 1) "Transaction saved" else "${saved.size} transactions saved"
            return
        }
        savedSummary = SavedSummary(
            id = System.nanoTime(),
            entries = saved.map { one ->
                SavedEntry(
                    transaction = one.transaction,
                    accountName = accounts.firstOrNull { it.id == one.transaction.accountId }?.name.orEmpty(),
                    currency = Currencies.clean(accounts.firstOrNull { it.id == one.transaction.accountId }?.currency),
                    tagNames = tags.filter { it.id in one.tagIds }.map { it.name },
                    itemNames = one.itemNames
                )
            },
            showAd = !AdFreePass.isActive
        )
        focusManager.clearFocus()
        snackbarMessage = null
        showSaved = true
    }

    // The tutorial belongs to the home screen: it waits while anything else is open
    val homeIsFree = !showAdd && !showSaved && !showCamera && !showVoice && !showSettings && !showAccounts &&
            !showHelp && !showAbout && !showProfile && !showStats && !selecting && !ocr.busy &&
            sharedImageUri == null && widgetAction == null && !tourTargets.waitingForSearch
    // A short pause after coming back, so each step arrives on its own
    var tourReady by remember { mutableStateOf(false) }
    LaunchedEffect(homeIsFree) {
        tourReady = false
        if (homeIsFree) {
            delay(600)
            fabVisible = true
            tourReady = true
        }
    }

    // "Show tutorial" (Profile and Help): back to the home screen, where the tutorial happens
    fun showTutorial() {
        focusManager.clearFocus()
        reopenMenuOnClose = false
        showHelp = false
        showSettings = false
        showProfile = false
        profileEditName = false
        fabVisible = true
        tourTargets.restart()
        settings.restartTour()
    }

    // Asked only after the tutorial is done or skipped, so the question does not get in its way
    if (!settings.tourPending) AskForDownloadNotification()

    // Ads (and the consent form, where one is needed) also wait for the tutorial. Nothing starts
    // during ad-free time.
    val activity = LocalActivity.current
    val adFree = AdFreePass.isActive
    LaunchedEffect(settings.tourPending, adFree, Ads.appStarts) {
        if (!settings.tourPending && !adFree && activity != null) Ads.start(activity)
    }
    // The ad for the "saved" screen is fetched well ahead: once ads are ready, and again after each
    // time it was used. Opening the Add page (or coming back to the app) replaces one that failed or
    // got too old.
    LaunchedEffect(showAdd, showSaved, Ads.ready, adFree, Ads.appStarts) {
        if (!showSaved && Ads.ready && !adFree) {
            delay(300)    // lets a page start opening or closing first
            savedAd.prepare()
        }
    }
    // Covered by another page, or the tutorial is running: no ad may be seen or tapped
    val adsCovered = settings.tourPending || showAdd || showSaved || showCamera || showVoice || showSettings ||
            showAccounts || showHelp || showAbout || showProfile || showStats || ocr.busy ||
            homeMenuOpen

    AppBackground {
        CompositionLocalProvider(LocalTourTargets provides tourTargets) {
            Box(modifier = Modifier.fillMaxSize()) {

                // ---------------- Home: the transactions list, with the Add button at the bottom.
                // ManuScaffold already insets for the status bar, navigation bar and keyboard.
                // While the ⋮ menu is open the home screen is blurred a little (Android 12+) and dimmed below
                val homeBlur by androidx.compose.animation.core.animateDpAsState(
                    if (homeMenuOpen) 6.dp else 0.dp, label = "homeBlur"
                )
                ManuScaffold(
                    // Only while the menu is open: blur(0.dp) would still wrap the whole screen in a clipping layer
                    modifier = if (homeBlur > 0.dp) Modifier.blur(homeBlur) else Modifier,
                    snackbarHost = {
                        ManuSnackbar(
                            message = snackbarMessage ?: "",
                            visible = snackbarMessage != null,
                            onDismiss = { snackbarMessage = null },
                            type = ManuSnackbarType.Success,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                ) { _ ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // Left to right opens the camera, right to left opens voice entry
                            .swipePeek(
                                enabled = !selecting,
                                onDrag = { peek = it },
                                onRelease = { direction ->
                                    scope.launch {
                                        val settle = androidx.compose.animation.core.Animatable(peek)
                                        settle.animateTo(direction.toFloat(), androidx.compose.animation.core.tween(if (direction != 0) 160 else 200)) {
                                            peek = value
                                        }
                                        if (direction != 0) {
                                            instantOpen = true
                                            // The phone's camera takes a moment to appear: keep the swipe page up until it does
                                            // (it is cleared when the camera comes back, or at once if it could not start)
                                            val holdForPhoneCamera = direction > 0 && settings.useSystemCamera
                                            cameraFromSwipe = holdForPhoneCamera
                                            if (direction > 0) openCamera() else openVoice()
                                            kotlinx.coroutines.delay(90)
                                            instantOpen = false
                                            if (holdForPhoneCamera && cameraFromSwipe) return@launch
                                        }
                                        peek = 0f
                                    }
                                }
                            )
                    ) {
                        TransactionsScreen(
                            dao = dao,
                            settings = settings,
                            accounts = accounts,
                            accountId = accountFilter,
                            onAccountChange = { accountFilter = it },
                            onOpenSettings = {
                                settingsStart = SettingsStart.LIST
                                reopenMenuOnClose = true
                                showSettings = true
                            },
                            onOpenExportImport = {
                                settingsStart = SettingsStart.EXPORT_IMPORT
                                reopenMenuOnClose = true
                                showSettings = true
                            },
                            onOpenRemoveAds = {
                                settingsStart = SettingsStart.REMOVE_ADS
                                reopenMenuOnClose = true
                                showSettings = true
                            },
                            onOpenHelp = { reopenMenuOnClose = true; showHelp = true },
                            onOpenAbout = { reopenMenuOnClose = true; showAbout = true },
                            onOpenProfile = { place ->
                                profileOrigin = place
                                profileEditName = false
                                showProfile = true
                            },
                            onEditProfileName = { place ->
                                profileOrigin = place
                                profileEditName = true
                                showProfile = true
                            },
                            reopenMenuSignal = menuReopenSignal,
                            onMenuVisibleChange = { homeMenuOpen = it },
                            onScan = { openCamera() },
                            onOpenStats = { filters, search, account ->
                                statsRequest = StatsRequest(filters, search, account)
                                showStats = true
                            },
                            onScrollDirection = { fabVisible = it },
                            addButtonBounds = { if (fabVisible && !selecting) fabBounds else null },
                            fabShown = fabVisible && !selecting,
                            onSelectionModeChange = { selecting = it },
                            searchRequested = searchRequested,
                            isOnTop = !showAdd && !showSaved && !showCamera && !showVoice && !showSettings &&
                                    !showAccounts && !showHelp && !showAbout && !showProfile && !showStats,
                            adsCovered = adsCovered,
                            onSearchRequestHandled = { searchRequested = false },
                            runInTransaction = { block -> database.withTransaction { block() } }
                        )

                        // Floating buttons at the bottom centre: camera (scan a receipt) on the left, + (add by hand)
                        // in the middle, mic (voice entry) on the right. They slip away while you scroll down
                        // the list, so they never cover a row (the "back to top" arrow takes their place),
                        // and return on scroll up.
                        AnimatedVisibility(
                            visible = fabVisible && !selecting,
                            enter = fadeIn() + scaleIn(),
                            exit = fadeOut() + scaleOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                                // Measured outside the grow / shrink animation, so it is the full size
                                .onGloballyPositioned { if (it.size.width > 0) fabBounds = it.boundsInRoot() }
                        ) {
                            QuickDock(
                                focused = dockFocus,
                                drag = if (peek != 0f) -peek else null,
                                addSlotModifier = Modifier.tourTarget(TourTarget.ADD),
                                onSelect = { slot ->
                                    // The bubble slides to the chosen button first, then its page opens
                                    dockFocus = slot
                                    scope.launch {
                                        kotlinx.coroutines.delay(if (slot == DOCK_ADD) 0L else 200L)
                                        when (slot) {
                                            DOCK_CAMERA -> openCamera()
                                            DOCK_VOICE -> openVoice()
                                            else -> {
                                                tourTargets.tried(TourTarget.ADD)
                                                openAddPage()
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                // ---------------- Every full-screen page below opens and closes the same way (ScreenTransitions.kt)
                // ---------------- Add transaction page slides in over the list
                ScreenTransition(visible = showAdd) {
                    AddTransactionScreen(
                        form = form,
                        accounts = accounts,
                        settings = settings,
                        // "+ New account" on the Add page: save it, then the page selects it
                        onAddAccount = { newAccount, onCreated ->
                            scope.launch {
                                var newId = 0L
                                if (safeWrite(context, "add the account") { newId = dao.insertAccount(newAccount) }) {
                                    onCreated(newId)
                                }
                            }
                        },
                        tags = tags,
                        // Pre-selects the most fitting tag from the title (history first, then keywords)
                        suggestTags = { title -> suggestTagIds(dao, title, form.description, tags) },
                        // "+ New tag" on the Add page: save it, then the page switches it on
                        onAddTag = { name, colorIndex, onCreated ->
                            scope.launch {
                                var newId = 0L
                                if (safeWrite(context, "add the tag") {
                                        newId = dao.findOrInsertTag(name, colorIndex)
                                    }
                                ) {
                                    onCreated(newId)
                                }
                            }
                        },
                        onClose = { showAdd = false },
                        onScan = { openCamera() },
                        // Save & exit on a recording with several entries: all marked ones, in one go
                        onSubmitAll = { entities, tagSets ->
                            scope.launch {
                                if (entities.isNotEmpty() &&
                                    !safeWrite(context, "save the transactions") {
                                        // The transactions and their tags go in together or not at all
                                        database.withTransaction {
                                            val ids = dao.insertAll(entities)
                                            val links = ids.flatMapIndexed { i, id ->
                                                tagSets.getOrElse(i) { emptySet() }.map { TransactionTagCrossRef(id.toInt(), it) }
                                            }
                                            if (links.isNotEmpty()) dao.insertTagLinks(links)
                                        }
                                    }
                                ) return@launch
                                if (entities.isNotEmpty()) withContext(Dispatchers.IO) { ActivityLog.recordEntry(context) }
                                DebugDataLog.markSavedAll(entities) { id -> accounts.firstOrNull { it.id == id }?.currency }   // debug builds only
                                val account = form.accountId
                                form.reset()
                                form.accountId = account
                                // Those saved one by one with "Save & next" come first, then the rest
                                val all = savedInThisGo.toList() + entities.mapIndexed { i, entity ->
                                    JustSaved(entity, tagSets.getOrElse(i) { emptySet() })
                                }
                                showAdd = false
                                if (all.isEmpty()) {
                                    snackbarMessage = "Nothing saved"
                                } else {
                                    showSavedScreen(all)
                                }
                            }
                        },
                        onSubmit = { entity, tagIds, stay, items ->
                            // Debug builds only: which entry of the scan / recording this is (kept before the form moves on)
                            val debugEntry = if (form.inBatch) form.batchIndex else 0
                            scope.launch {
                                // An image in the form that is not kept ("Include image" unticked) is deleted after saving
                                val unusedImage = form.imageFile?.takeIf { it != entity.imageFile }
                                // If saving fails the form stays open with everything the user typed
                                if (!safeWrite(context, "save the transaction") { dao.insertWithTags(entity, tagIds, items) }) return@launch
                                if (unusedImage != null) ReceiptStore.delete(context, unusedImage)
                                withContext(Dispatchers.IO) { ActivityLog.recordEntry(context) }
                                DebugDataLog.markSaved(entity, debugEntry, accounts.firstOrNull { it.id == entity.accountId }?.currency)
                                val justSaved = JustSaved(entity, tagIds, items.map { it.name })
                                if (stay) {
                                    // Save & next goes straight on to the next entry
                                    savedInThisGo.add(justSaved)
                                    snackbarMessage = "Transaction saved"
                                    // Save & next: the next spoken entry, or an empty form
                                    if (!form.nextFromBatch()) {
                                        val account = form.accountId
                                        form.reset()
                                        form.accountId = account
                                    }
                                } else {
                                    val all = savedInThisGo.toList() + justSaved
                                    form.reset()
                                    showAdd = false
                                    showSavedScreen(all)
                                }
                            }
                        }
                    )
                }

                // ---------------- Debug builds only: the scanned photo with tappable words, before the form
                reviewing?.let { o ->
                    ReviewScreen(
                        outcome = o,
                        onCancel = {
                            reviewing = null
                            dropScanImage()
                        },
                        onNext = { parsed ->
                            reviewing = null
                            scope.launch { handleOutcome(OcrOutcome(o.text, parsed, o.suggestions)) }
                        }
                    )
                }

                // ---------------- After saving: the tick, what was saved, and an ad (SavedScreen.kt)
                ScreenTransition(visible = showSaved, enter = fadeIn(), exit = fadeOut()) {
                    savedSummary?.let { summary ->
                        key(summary.id) {
                            SavedScreen(
                                summary = summary,
                                adHolder = savedAd,
                                active = showSaved,
                                onAddMore = {
                                    if (showSaved) {
                                        showSaved = false
                                        openAddPage()
                                    }
                                },
                                onDone = { showSaved = false }
                            )
                        }
                    }
                }

                // ---------------- Stats chart (opened by tapping the balance card)
                ScreenTransition(visible = showStats) {
                    StatsScreen(
                        dao = dao,
                        request = statsRequest,
                        settings = settings,
                        accounts = accounts,
                        onClose = { showStats = false }
                    )
                }

                // ---------------- Dim layer behind the ⋮ menu and its profile card (the menu windows float above it)
                androidx.compose.animation.AnimatedVisibility(
                    visible = homeMenuOpen,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut()
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)))
                }

                // ---------------- Profile page: grows out of the card beside the ⋮ menu, and going back
                // returns to the dimmed home screen with the menu open
                RevealFromCard(visible = showProfile, origin = profileOrigin) {
                    ProfileScreen(
                        settings = settings,
                        dao = dao,
                        accounts = accounts,
                        onOpenSettings = {
                            settingsStart = SettingsStart.LIST
                            showSettings = true
                        },
                        onOpenExportImport = {
                            settingsStart = SettingsStart.EXPORT_IMPORT
                            showSettings = true
                        },
                        onOpenRemoveAds = {
                            settingsStart = SettingsStart.REMOVE_ADS
                            showSettings = true
                        },
                        onOpenHelp = { showHelp = true },
                        onOpenAbout = { showAbout = true },
                        onShowTutorial = { showTutorial() },
                        onClose = { closeProfile() },
                        editNameOnOpen = profileEditName,
                        onEditNameShown = { profileEditName = false }
                    )
                }

                // ---------------- Settings page
                ScreenTransition(visible = showSettings) {
                    SettingsScreen(
                        startWith = settingsStart,
                        settings = settings,
                        database = database,
                        onManageAccounts = { showAccounts = true },
                        onClose = { showSettings = false }
                    )
                }

                // ---------------- Accounts page (over Settings, which opens it)
                ScreenTransition(visible = showAccounts) {
                    AccountsScreen(
                        accounts = accounts,
                        onClose = { showAccounts = false },
                        onAdd = { scope.launch { safeWrite(context, "add the account") { dao.insertAccount(it) } } },
                        onUpdate = { scope.launch { safeWrite(context, "save the account") { dao.updateAccount(it) } } },
                        onDelete = { id ->
                            scope.launch {
                                // Delete the transactions, then the account, as one step: either both happen or neither
                                var images = emptyList<String>()
                                val deleted = safeWrite(context, "delete the account") {
                                    database.withTransaction {
                                        images = dao.imageFilesOfAccount(id)
                                        dao.deleteTransactionsOfAccount(id)
                                        dao.deleteAccount(id)
                                    }
                                }
                                // Their images go too (after the database change worked)
                                if (deleted && images.isNotEmpty()) {
                                    withContext(Dispatchers.IO) { ReceiptStore.deleteAll(context, images) }
                                }
                            }
                        }
                    )
                }

                // ---------------- Help page
                ScreenTransition(visible = showHelp) {
                    HelpScreen(
                        onClose = { showHelp = false },
                        onShowTutorial = { showTutorial() }
                    )
                }

                // ---------------- About page
                ScreenTransition(visible = showAbout) {
                    AboutScreen(onClose = { showAbout = false })
                }

                // ---------------- Camera slides in over everything from the left (the swipe that opens it
                // goes left to right) and leaves the same way. The camera itself starts only once the
                // slide has finished, so starting it never makes the animation stutter.
                // The page following the finger during a swipe (the real page replaces it when the swipe ends)
                SwipePeekPanel(peek, showTips = settings.voiceTips, blankCamera = settings.useSystemCamera)

                ScreenTransition(
                    visible = showCamera,
                    enter = if (instantOpen) androidx.compose.animation.EnterTransition.None else CameraEnter,
                    exit = CameraExit
                ) {
                    CameraScreen(
                        isOpen = showCamera,
                        enterFinished = transition.currentState == EnterExitState.Visible,
                        onClose = { showCamera = false },
                        onPhotoSaved = { lastPhotoUri = it },
                        onImageReady = { uri ->
                            showCamera = false   // back first
                            startScan(uri)       // then the Add page opens, filled in
                        }
                    )
                }

                // ---------------- Voice entry, over everything
                ScreenTransition(
                    visible = showVoice,
                    enter = if (instantOpen) androidx.compose.animation.EnterTransition.None else ScreenEnter
                ) {
                    VoiceScreen(
                        showTips = settings.voiceTips,
                        autoListen = settings.voiceAutoListen,
                        sounds = settings.voiceSounds,
                        onClose = { showVoice = false },
                        onHeard = { text ->
                            // Same as the + button: start from your defaults, then fill what was heard
                            if (form.isBlank) form.useDefaults()
                            form.accountId = startingAccountId()
                            fillFromSpeech(form, text)
                            showVoice = false
                            showAdd = true
                        }
                    )
                }

                // ---------------- Shown briefly while a scanned image is being read
                if (ocr.busy) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                // ---------------- First-run tutorial, on top of the home screen (Tour.kt)
                if (settings.tourPending && homeIsFree && tourReady) {
                    HomeTour(
                        targets = tourTargets,
                        onSkip = { settings.finishTour() },
                        onSwipeLeft = { openVoice() },
                        onSwipeRight = { openCamera() }
                    )
                }
            }
        }
    }
}