package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.ffmpeg.FfmpegNativeBridge
import com.example.ui.components.NexoraTopBar
import com.example.ui.components.StudioCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalNexoraColors

@Composable
fun AboutScreen(onBack: (() -> Unit)? = null) {
    val ext = LocalNexoraColors.current

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("about_screen"),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NexoraTopBar(
                    title = "About",
                    onBack = onBack,
                )
            }

            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(24.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(ext.brandGradientStart, ext.brandGradientEnd),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("NEXORA AUDIO SYNC", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Developer: Nexora",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME} • ${BuildConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.OfflineBolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Offline Sync Pipeline", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "• Iterative Radix-2 Cooley-Tukey FFT cross-correlation & GCC-PHAT\n" +
                                "• Normalized Cross-Correlation with prefix-sum energy windowing\n" +
                                "• Onset-energy envelope matching for cross-language dubs\n" +
                                "• Audalign-inspired spectral constellation peak fingerprinting\n" +
                                "• Multi-segment MAD outlier rejection & Theil-Sen drift regression\n" +
                                "• Active Backend: ${FfmpegNativeBridge.engineSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Delay Convention", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Positive (+ms): Target dubbed audio is ahead of reference — delay target audio by +ms.\n" +
                                "Negative (-ms): Target dubbed audio is behind reference — advance target audio by |ms|.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                StudioCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Policy, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Privacy & Open Source Licenses", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Zero cloud uploads. Zero analytics. Zero broad storage permissions.\n\n" +
                                "Built with AndroidX Jetpack Compose, Material 3, Room, DataStore, Kotlin Coroutines, and Coil (Apache 2.0). " +
                                "Fonts: Space Grotesk, Inter, and JetBrains Mono (SIL Open Font License 1.1). " +
                                "Optional custom ARM64 FFmpeg module uses LGPLv2.1+ headers (no retired FFmpegKit).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
