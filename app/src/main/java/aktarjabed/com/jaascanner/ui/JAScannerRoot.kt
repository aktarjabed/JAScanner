// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/JAScannerRoot.kt
package aktarjabed.com.jaascanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import aktarjabed.com.jaascanner.container
import aktarjabed.com.jaascanner.data.ThemeMode
import aktarjabed.com.jaascanner.ui.camera.CameraScanScreen
import aktarjabed.com.jaascanner.ui.cards.CardScanScreen
import aktarjabed.com.jaascanner.ui.components.PasswordPrompt
import aktarjabed.com.jaascanner.ui.editor.EditorScreen
import aktarjabed.com.jaascanner.ui.form.FormScreen
import aktarjabed.com.jaascanner.ui.home.HomeScreen
import aktarjabed.com.jaascanner.ui.lock.LockScreen
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.ocr.OcrScreen
import aktarjabed.com.jaascanner.ui.outline.OutlineScreen
import aktarjabed.com.jaascanner.ui.pages.PagesScreen
import aktarjabed.com.jaascanner.ui.reader.ReaderScreen
import aktarjabed.com.jaascanner.ui.qr.QrScreen
import aktarjabed.com.jaascanner.ui.theme.JAScannerTheme
import aktarjabed.com.jaascanner.ui.tools.ToolScreen
import aktarjabed.com.jaascanner.ui.viewer.ViewerScreen

@Composable
fun JAScannerRoot(app: AppViewModel) {
    val container = LocalContext.current.container
    val settings = app.settings

    JAScannerTheme(settings?.themeMode ?: ThemeMode.System, dynamicColor = settings?.useDynamicColor ?: false) {
        Surface(Modifier.fillMaxSize()) {
            val snackbarHost = remember { SnackbarHostState() }
            // Messages posted while the lock screen is up are held, not shown over it, and are
            // delivered once the user unlocks. The collector itself must stay alive the whole time
            // or a posted message would be lost (Messenger is a SharedFlow without replay).
            val heldWhileLocked = remember { mutableListOf<String>() }
            LaunchedEffect(Unit) {
                container.messenger.messages.collect { text ->
                    if (app.lockState == LockState.Unlocked) {
                        snackbarHost.showSnackbar(text)
                    } else {
                        heldWhileLocked.add(text)
                    }
                }
            }
            LaunchedEffect(app.lockState) {
                if (app.lockState == LockState.Unlocked && heldWhileLocked.isNotEmpty()) {
                    val held = heldWhileLocked.toList()
                    heldWhileLocked.clear()
                    held.forEach { snackbarHost.showSnackbar(it) }
                } else if (app.lockState == LockState.Locked) {
                    snackbarHost.currentSnackbarData?.dismiss()
                }
            }
            Box(Modifier.fillMaxSize()) {
                when (app.lockState) {
                    LockState.SettingsUnavailable -> Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Your privacy settings could not be read. Your documents are hidden.")
                        Button(onClick = app::retrySettings) { Text("Retry") }
                    }
                    LockState.Checking -> Unit
                    LockState.Locked -> LockScreen(app)
                    LockState.Unlocked -> Navigation(app)
                }
                if (app.lockState == LockState.Unlocked) {
                    SnackbarHost(
                        hostState = snackbarHost,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp),
                    )
                    val sharedPassword by app.pendingSharedPassword.collectAsStateWithLifecycle()
                    sharedPassword?.let { pending ->
                        PasswordPrompt(
                            busy = pending.busy,
                            error = pending.error,
                            dialogKey = pending.uri,
                            message = "This shared PDF is password-protected. Enter its password to import an unlocked copy.",
                            onConfirm = app::submitSharedPassword,
                            onDismiss = app::cancelSharedPassword,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Navigation(app: AppViewModel) {
    val holder = rememberSaveableStateHolder()
    val priorEntries = remember(holder) { mutableSetOf<Long>() }
    val liveEntries = app.stack.mapTo(mutableSetOf()) { it.id }
    SideEffect {
        // Keep the state of screens still reachable by Back, but drop permanently removed entries.
        (priorEntries - liveEntries).forEach(holder::removeState)
        priorEntries.clear()
        priorEntries.addAll(liveEntries)
    }
    BackHandler(enabled = app.stack.size > 1) { app.pop() }

    val screen = app.stack.lastOrNull() ?: return
    val owner = app.ownerFor(screen)
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        key(screen.id) {
            holder.SaveableStateProvider(screen.id) {
                when (screen) {
                    Screen.Home -> HomeScreen(app)
                    is Screen.Viewer -> ViewerScreen(app, screen.documentId)
                    is Screen.Outline -> OutlineScreen(app, screen.documentId)
                    is Screen.Editor -> EditorScreen(app, screen.documentId, screen.id)
                    is Screen.Ocr -> OcrScreen(app, screen.documentId)
                    is Screen.Tool -> ToolScreen(app, screen.kind, screen.preselectedIds)
                    is Screen.Qr -> QrScreen(app)
                    is Screen.Cards -> CardScanScreen(app, screen.id)
                    is Screen.CameraScan -> CameraScanScreen(app, screen.id)
                    is Screen.Form -> FormScreen(app, screen.documentId)
                    is Screen.Pages -> PagesScreen(app, screen.documentId, screen.id)
                    is Screen.Reader -> ReaderScreen(app, screen.documentId)
                }
            }
        }
    }
}
