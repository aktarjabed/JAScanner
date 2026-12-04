package aktarjabed.com.jaascanner.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.Surface
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import aktarjabed.com.jaascanner.container
import aktarjabed.com.jaascanner.core.findActivity
import aktarjabed.com.jaascanner.ui.AppViewModel
import aktarjabed.com.jaascanner.ui.containerViewModel
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.nav.ToolKind
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The phone's own camera, used when Google's document scanner cannot start (for example on a
 * phone without Play services, or with an out-of-date scanner module). Camera access is asked for
 * at runtime with the Activity Result API, only on this screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScanScreen(app: AppViewModel, screenId: Long) {
    val context = LocalContext.current
    val container = context.container
    val vm = containerViewModel { CameraScanViewModel(it) }
    val activity = context.findActivity()
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    var hasFlash by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            permanentlyDenied = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
        }
    }

    // Re-check after a trip to the system settings page.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (hasPermission) permanentlyDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // Pictures from a session that died with the process would otherwise sit in the cache forever.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
            captureDir(context).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    // A camera without a flash must not leave a torch button that does nothing.
    LaunchedEffect(hasFlash) {
        if (!hasFlash) torchOn = false
    }

    val close: () -> Unit = {
        vm.discard()
        app.pop()
    }
    BackHandler(enabled = !vm.saving) {
        if (vm.reviewMode) vm.backToCamera() else close()
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    if (hasPermission && !vm.reviewMode) {
        CameraBinding(
            previewView = previewView,
            imageCapture = imageCapture,
            lensFacing = lensFacing,
            torchOn = torchOn,
            onCameraChanged = { camera -> hasFlash = camera?.cameraInfo?.hasFlashUnit() == true },
            onError = { cameraError = it },
        )
    }

    val takePicture: () -> Unit = {
        if (!hasPermission || capturing || vm.saving || vm.reviewMode ||
            vm.pageCount >= CameraScanViewModel.MAX_PAGES
        ) {
            if (vm.pageCount >= CameraScanViewModel.MAX_PAGES) {
                container.messenger.post("That is the most pages one scan can hold. Tap Done to save them.")
            }
        } else {
            capturing = true
            imageCapture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
            val file = File(captureDir(context), "page-${System.currentTimeMillis()}.jpg")
            val options = ImageCapture.OutputFileOptions.Builder(file).build()
            imageCapture.takePicture(
                options,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (!vm.add(file)) {
                            container.messenger.post("That is the most pages one scan can hold.")
                        }
                        capturing = false
                    }

                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        capturing = false
                        container.messenger.post("The picture could not be taken. Try again.")
                    }
                },
            )
        }
    }

    val canReview = vm.pageCount > 0 && !vm.saving && !capturing

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = { if (vm.reviewMode) vm.backToCamera() else close() },
                        enabled = !vm.saving,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (vm.reviewMode) "Back to camera" else "Cancel",
                        )
                    }
                },
                title = { Text(if (vm.reviewMode) "Review scan" else "Scan with camera") },
                actions = {
                    if (!vm.reviewMode) {
                        TextButton(onClick = { vm.startReview() }, enabled = canReview) {
                            Text(
                                if (vm.pageCount > 0) "Done (${vm.pageCount})" else "Done",
                                color = if (canReview) Color.White else Color.White.copy(alpha = 0.45f),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                vm.reviewMode -> ScanReviewPane(
                    pages = vm.review,
                    saving = vm.saving,
                    onRotate = vm::rotate,
                    onMove = vm::move,
                    onRemove = vm::remove,
                    onSetFilter = vm::setFilter,
                    onApplyFilterToAll = vm::applyFilterToAll,
                    onSave = { vm.save(context, app.navigation.onSaved(screenId)) },
                    onBack = vm::backToCamera,
                )

                !hasPermission -> PermissionContent(
                    permanentlyDenied = permanentlyDenied,
                    onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onOpenSettings = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    },
                    onUsePictures = {
                        vm.discard()
                        app.replaceTopIfCurrent(screenId, Screen.Tool(ToolKind.ImagesToPdf))
                    },
                )

                else -> {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                    if (showGrid) GridOverlay(Modifier.fillMaxSize())
                    cameraError?.let { message ->
                        Text(
                            message,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .background(Color.Black.copy(alpha = 0.6f))
                                .padding(16.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasFlash) {
                            FilterChip(
                                selected = torchOn,
                                onClick = { torchOn = !torchOn },
                                enabled = !vm.saving,
                                label = { Text("Torch") },
                            )
                        }
                        FilterChip(
                            selected = showGrid,
                            onClick = { showGrid = !showGrid },
                            label = { Text("Grid") },
                        )
                        FilterChip(
                            selected = lensFacing == CameraSelector.LENS_FACING_FRONT,
                            onClick = {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
                                    CameraSelector.LENS_FACING_BACK
                                } else {
                                    CameraSelector.LENS_FACING_FRONT
                                }
                            },
                            label = {
                                Text(if (lensFacing == CameraSelector.LENS_FACING_FRONT) "Front" else "Back")
                            },
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            when {
                                vm.pageCount == 0 -> "Line up the page and take a picture."
                                vm.pageCount == 1 -> "1 page captured"
                                else -> "${vm.pageCount} pages captured"
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { vm.removeLast() },
                                enabled = vm.pageCount > 0 && !vm.saving,
                            ) { Text("Undo last", color = Color.White) }
                            Button(onClick = takePicture, enabled = !capturing && !vm.saving) {
                                Text(if (capturing) "Taking..." else "Take picture")
                            }
                        }
                    }
                }
            }

            if (vm.saving) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            "Making the PDF... ${vm.progress} of ${vm.total}",
                            color = Color.White,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Three evenly spaced lines in each direction, the usual help for holding the page square. */
@Composable
private fun GridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val color = Color.White.copy(alpha = 0.45f)
        val stroke = 1.dp.toPx()
        val stepX = size.width / 3f
        val stepY = size.height / 3f
        for (line in 1..2) {
            drawLine(color, Offset(stepX * line, 0f), Offset(stepX * line, size.height), stroke)
            drawLine(color, Offset(0f, stepY * line), Offset(size.width, stepY * line), stroke)
        }
    }
}

@Composable
private fun PermissionContent(
    permanentlyDenied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onUsePictures: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Camera access is needed to scan with this phone's camera.",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            "JAScanner asks only when you open this screen. You can also add pictures through " +
                "Photos to PDF instead.",
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.height(8.dp))
        if (permanentlyDenied) {
            Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 20.dp)) {
                Text("Open app settings")
            }
            Text(
                "Choose Permissions, then Camera, and allow it.",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            Button(onClick = onRequest, modifier = Modifier.padding(top = 20.dp)) {
                Text("Allow camera")
            }
        }
        TextButton(onClick = onUsePictures, modifier = Modifier.padding(top = 8.dp)) {
            Text("Use Photos to PDF instead", color = Color.White)
        }
    }
}

/**
 * Binds CameraX to the screen's lifecycle; unbound again when the screen goes away or the lens
 * changes. Rebinding on a lens switch also makes the torch choice apply to the new camera.
 */
@Composable
private fun CameraBinding(
    previewView: PreviewView,
    imageCapture: ImageCapture,
    lensFacing: Int,
    torchOn: Boolean,
    onCameraChanged: (Camera?) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var camera by remember { mutableStateOf<Camera?>(null) }
    val currentOnError by rememberUpdatedState(onError)
    val currentOnCameraChanged by rememberUpdatedState(onCameraChanged)

    DisposableEffect(lifecycleOwner, previewView, imageCapture, lensFacing) {
        var provider: ProcessCameraProvider? = null
        var boundPreview: Preview? = null
        var disposed = false
        val executor = ContextCompat.getMainExecutor(context)
        val future = try {
            ProcessCameraProvider.getInstance(context)
        } catch (error: Throwable) {
            currentOnError("The camera could not start on this phone.")
            null
        }
        if (future != null) {
            future.addListener(
                {
                    if (!disposed) try {
                        val bound = future.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                        // Honour the requested lens when the phone has it, otherwise fall back to
                        // whichever camera does exist instead of failing to start at all.
                        val selector = when {
                            lensFacing == CameraSelector.LENS_FACING_FRONT &&
                                bound.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            bound.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                CameraSelector.DEFAULT_BACK_CAMERA
                            else -> CameraSelector.DEFAULT_FRONT_CAMERA
                        }
                        provider = bound
                        boundPreview = preview
                        camera = bound.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                        currentOnCameraChanged(camera)
                    } catch (error: Exception) {
                        currentOnError("The camera could not start on this phone.")
                    }
                },
                executor,
            )
        }
        onDispose {
            disposed = true
            camera = null
            currentOnCameraChanged(null)
            boundPreview?.let { provider?.unbind(it, imageCapture) }
        }
    }

    // enableTorch must be repeated after a lens switch, because the new camera starts with its
    // light off. Doing it here keeps the screen from holding a Camera reference of its own.
    LaunchedEffect(camera, torchOn) {
        val bound = camera ?: return@LaunchedEffect
        bound.cameraControl.enableTorch(torchOn && bound.cameraInfo.hasFlashUnit())
    }
}

private fun captureDir(context: android.content.Context): File =
    File(context.cacheDir, "camera-scan").apply { mkdirs() }
