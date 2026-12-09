package com.gefuhlskarte.citymood.ui_screens.camera

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gefuhlskarte.citymood.camera.FaceAnalysisUpdate
import com.gefuhlskarte.citymood.camera.FaceAnalyzer
import com.gefuhlskarte.citymood.emotion.BasicEmotion
import com.gefuhlskarte.citymood.emotion.EmotionReading
import com.gefuhlskarte.citymood.emotion.MiniXceptionClassifier
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private val Teal = Color(0xFF237C72)
private val Ink = Color(0xFF243431)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    onMoodSelected: (reading: EmotionReading) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var update by remember { mutableStateOf<FaceAnalysisUpdate?>(null) }

    // Un singur fir pentru analiză și un singur model, create o dată pentru acest ecran.
    val cameraExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val analyzerResult = remember {
        runCatching { FaceAnalyzer(MiniXceptionClassifier(context)) { update = it } }
            .onFailure { Log.e("CameraScreen", "Could not load the emotion model", it) }
    }
    val analyzer: FaceAnalyzer? = analyzerResult.getOrNull()
    val modelError = analyzerResult.exceptionOrNull()
        ?.let { "Could not load the emotion model: ${it.localizedMessage}" }

    DisposableEffect(Unit) {
        onDispose {
            // Închidem modelul pe același fir pe care rulează analiza.
            cameraExecutor.execute { analyzer?.close() }
            cameraExecutor.shutdown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Detectează Starea") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Înapoi"
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                !hasCameraPermission -> CenteredMessage(
                    "Aplicația are nevoie de permisiunea de cameră pentru a citi emoțiile feței."
                )

                analyzer == null -> CenteredMessage(modelError ?: "The emotion model is not available.")

                else -> {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

                            cameraProviderFuture.addListener({
                                val cameraProvider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }

                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                                    .build()
                                    .also { it.setAnalyzer(cameraExecutor, analyzer) }

                                try {
                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_FRONT_CAMERA,
                                        preview,
                                        imageAnalysis
                                    )
                                } catch (e: Exception) {
                                    Log.e("CameraScreen", "Camera binding failed", e)
                                }
                            }, ContextCompat.getMainExecutor(ctx))

                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    EmotionPanel(
                        update = update,
                        onConfirm = onMoodSelected,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmotionPanel(
    update: FaceAnalysisUpdate?,
    onConfirm: (EmotionReading) -> Unit,
    modifier: Modifier = Modifier
) {
    val reading = update?.reading

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.95f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (reading == null) {
                Text(
                    text = update?.hint ?: "Starting camera…",
                    fontSize = 16.sp,
                    color = Ink,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                // Emoția dominantă și starea propusă pentru aplicație
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = reading.dominant.emoji, fontSize = 30.sp)
                    Column {
                        Text(
                            text = "${reading.dominant.label} · ${percent(reading.confidence)}",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Ink
                        )
                        Text(
                            text = "Stare propusă: ${reading.appEmoji} ${reading.appMood}",
                            fontSize = 14.sp,
                            color = Teal
                        )
                    }
                }

                // Cele 7 probabilități
                BasicEmotion.entries
                    .sortedByDescending { reading.probabilityOf(it) }
                    .forEach { emotion ->
                        ProbabilityRow(emotion, reading.probabilityOf(emotion))
                    }

                Text(
                    text = String.format(
                        Locale.US,
                        "Reliability %s · valence %+.2f · arousal %.2f",
                        percent(reading.reliability), reading.valence, reading.arousal
                    ),
                    fontSize = 12.sp,
                    color = Ink.copy(alpha = 0.75f)
                )

                update?.hint?.takeIf { it != "Analysing…" }?.let {
                    Text(text = it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }

                Button(
                    onClick = { onConfirm(reading) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Teal),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Alege această stare", fontWeight = FontWeight.Bold)
                }
            }

            if (update != null && update.framesPerSecond > 0f) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%s · %.1f fps · %d ms/frame · processed on device",
                        MiniXceptionClassifier.MODEL_NAME, update.framesPerSecond, update.inferenceMs
                    ),
                    fontSize = 10.sp,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun ProbabilityRow(emotion: BasicEmotion, probability: Float) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "${emotion.emoji} ${emotion.label}",
            fontSize = 12.sp,
            color = Ink,
            modifier = Modifier.width(96.dp)
        )
        LinearProgressIndicator(
            progress = { probability },
            modifier = Modifier
                .weight(1f)
                .height(6.dp),
            color = Teal,
            trackColor = Teal.copy(alpha = 0.15f)
        )
        Text(
            text = percent(probability),
            fontSize = 12.sp,
            color = Ink,
            modifier = Modifier.width(40.dp)
        )
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Ink)
    }
}

private fun percent(value: Float): String = String.format(Locale.US, "%.0f%%", value * 100)
