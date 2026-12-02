// FILE: app/src/main/java/aktarjabed/com/jaascanner/MainActivity.kt
package aktarjabed.com.jaascanner

import android.content.ClipData
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.BadParcelableException
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import aktarjabed.com.jaascanner.core.MAX_EXTERNAL_INTENT_ITEMS_TO_INSPECT
import aktarjabed.com.jaascanner.core.MAX_EXTERNAL_PDFS_PER_REQUEST
import aktarjabed.com.jaascanner.ui.AppViewModel
import aktarjabed.com.jaascanner.ui.JAScannerRoot

/** FragmentActivity (not ComponentActivity) because BiometricPrompt needs it for the app lock. */
class MainActivity : FragmentActivity() {

    private val appViewModel: AppViewModel by viewModels {
        viewModelFactory {
            initializer { AppViewModel((application as JAScannerApp).container) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Only the first launch acts on the intent; a rotation must not re-import the same file.
        if (savedInstanceState == null) handleIntent(intent)

        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val secure = appViewModel.settings?.blockScreenshots != false
            SideEffect {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            JAScannerRoot(appViewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appViewModel.onActivityStarted()
    }

    override fun onStop() {
        super.onStop()
        appViewModel.onActivityStopped()
    }

    private fun handleIntent(intent: Intent) {
        try {
            when (intent.action) {
                Intent.ACTION_VIEW -> handlePdfUris(intent, listOfNotNull(intent.data))
                Intent.ACTION_SEND -> {
                    val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    handlePdfUris(intent, listOfNotNull(uri))
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                    handlePdfUris(intent, uris)
                }
                ACTION_SCAN -> appViewModel.requestScan()
            }
        } catch (_: BadParcelableException) {
            badIntent()
        } catch (_: ClassCastException) {
            badIntent()
        }
    }

    /**
     * Collects bounded, distinct content URIs and validates PDF bytes again while copying.
     * ClipDescription lists MIME types for the whole clip, not by item index.
     */
    private fun handlePdfUris(intent: Intent, extras: List<Uri>) {
        val clip: ClipData? = intent.clipData
        val pdfs = LinkedHashSet<Uri>(MAX_EXTERNAL_PDFS_PER_REQUEST)
        var truncated = false

        fun offer(uri: Uri?) {
            if (uri?.scheme != ContentResolver.SCHEME_CONTENT || uri in pdfs) return
            if (pdfs.size >= MAX_EXTERNAL_PDFS_PER_REQUEST) truncated = true
            else pdfs.add(uri)
        }

        val intentMime = intent.type
        val acceptsExtras = intentMime == null || intentMime == "*/*" ||
            intentMime.equals("application/pdf", ignoreCase = true)
        if (acceptsExtras) {
            val inspected = minOf(extras.size, MAX_EXTERNAL_INTENT_ITEMS_TO_INSPECT)
            truncated = truncated || inspected < extras.size
            for (index in 0 until inspected) offer(extras[index])
        }
        if (clip != null && (acceptsExtras || clip.description.hasMimeType("application/pdf"))) {
            val inspected = minOf(clip.itemCount, MAX_EXTERNAL_INTENT_ITEMS_TO_INSPECT)
            truncated = truncated || inspected < clip.itemCount
            for (index in 0 until inspected) offer(clip.getItemAt(index)?.uri)
        }
        if (pdfs.isEmpty()) badIntent() else appViewModel.openExternalPdfs(pdfs, truncated)
    }

    private fun badIntent() {
        (application as JAScannerApp).container.messenger.post("That app did not send a readable PDF.")
    }

    companion object {
        const val ACTION_SCAN = "aktarjabed.com.jaascanner.action.SCAN"
    }
}
