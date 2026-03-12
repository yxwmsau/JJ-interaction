package com.realitylink.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.LoadingOverlay
import com.realitylink.ui.components.VoiceInputButton
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

@Composable
fun HomeScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var voiceText by remember { mutableStateOf(state.voiceCommand) }
    var showTextInput by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }

    val imageCapture = remember { ImageCapture.Builder().build() }

    // SpeechRecognizer gives programmatic start/stop control (no full-screen dialog).
    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context))
            SpeechRecognizer.createSpeechRecognizer(context)
        else null
    }

    // rememberUpdatedState ensures the listener callbacks always see the latest lambdas
    // without needing to re-register the listener on every recomposition.
    val currentOnResult by rememberUpdatedState { text: String ->
        voiceText = text
        viewModel.updateVoiceCommand(text)
    }
    val currentOnStop by rememberUpdatedState { isListening = false }

    // Register the listener exactly once (when speechRecognizer is created / changes).
    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                currentOnStop()
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) currentOnResult(matches[0])
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) currentOnResult(matches[0])
            }
            override fun onError(error: Int) { currentOnStop() }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        onDispose { speechRecognizer?.destroy() }
    }

    fun startListeningNow() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "描述空间和需求，例如：沙发区太空，想更温馨一点")
        }
        try {
            isListening = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
        }
    }

    // Requests RECORD_AUDIO; on grant, starts listening.
    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> if (granted) startListeningNow() },
    )

    fun toggleSpeech() {
        if (isListening) {
            // Second tap: stop listening immediately.
            try { speechRecognizer?.stopListening() } catch (_: Exception) {}
            isListening = false
        } else {
            // First tap: check permission then start.
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startListeningNow()
            } else {
                audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    fun captureAndAnalyze() {
        val file = File(context.cacheDir, "scene_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val bytes = file.readBytes()
                    file.delete()
                    viewModel.analyzeScene(bytes, voiceText)
                }

                override fun onError(exc: ImageCaptureException) {
                    // Fallback: analyze without image
                    viewModel.analyzeScene(null, voiceText)
                }
            },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Camera Preview as background
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture,
                        )
                    } catch (_: Exception) {
                        // Camera not available (emulator)
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Top gradient overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                    ),
                ),
        )

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "RealityLink",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.weight(1f))
            // Settings / legacy entry
            IconButton(
                onClick = { viewModel.navigateTo(FlowScreen.Legacy) },
            ) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "测试工具",
                    tint = Color.White,
                )
            }
        }

        // Bottom panel overlay
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                    ),
                )
                .padding(bottom = 32.dp, start = 20.dp, end = 20.dp, top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Instruction hint
            Text(
                text = "对准你想改造的空间，说出你的需求",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Voice command display / text input
            AnimatedVisibility(visible = voiceText.isNotBlank() || showTextInput) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.15f),
                    ) {
                        OutlinedTextField(
                            value = voiceText,
                            onValueChange = {
                                voiceText = it
                                viewModel.updateVoiceCommand(it)
                            },
                            placeholder = {
                                Text(
                                    "描述你的需求，例如：这个空间想更柔和，适合小户型",
                                    color = Color.White.copy(alpha = 0.5f),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = Color.White,
                            ),
                            singleLine = true,
                        )
                    }

                    if (isListening || voiceText.isNotBlank()) {
                        Text(
                            text = if (isListening) "正在语音转文字，识别结果会实时显示，可识别后继续编辑"
                            else "当前语音转写/需求：$voiceText",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Keyboard toggle
                IconButton(
                    onClick = { showTextInput = !showTextInput },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.White.copy(alpha = 0.15f), CircleShape),
                ) {
                    Icon(
                        imageVector = if (showTextInput) Icons.Default.Mic else Icons.Default.Edit,
                        contentDescription = "切换输入方式",
                        tint = Color.White,
                    )
                }

                // Voice button (center, large)
                VoiceInputButton(
                    isListening = isListening,
                    onClick = { toggleSpeech() },
                )

                // Analyze button
                IconButton(
                    onClick = { captureAndAnalyze() },
                    enabled = !state.analyzeLoading,
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            if (!state.analyzeLoading) MaterialTheme.colorScheme.primary
                            else Color.White.copy(alpha = 0.15f),
                            CircleShape,
                        ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = "开始分析",
                        tint = Color.White,
                    )
                }
            }
        }

        // Error snackbar
        if (state.analyzeError != null) {
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                action = {
                    TextButton(onClick = { viewModel.analyzeScene(state.sceneImageBytes, voiceText) }) {
                        Text("重试", color = Color.White)
                    }
                },
            ) {
                Text(state.analyzeError)
            }
        }

        // Loading overlay
        if (state.analyzeLoading) {
            LoadingOverlay(message = "正在理解你的空间...")
        }
    }
}
