package com.music.spotui.ui.screens.SpotifyLogin.module

import android.content.Context
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.spotui.ui.screens.SpotifyLogin.adblock.AdvancedAdBlocker
import com.music.spotui.ui.screens.SpotifyLogin.adblock.FilterListUpdater
import com.music.spotui.ui.screens.SpotifyLogin.webview.WebViewKit

private enum class WebStudioTab(val label: String) {
    OVERVIEW("Dashboard"),
    MRBEAN("MrBean Jetty"),
    SECURITY("Security & AdBlock"),
    THREADS("Threads"),
    TERMINAL("Terminal"),
}

@Composable
internal fun AuthWebStudioModal(
    context: Context,
    activeUrl: String,
    activeWebView: WebView?,
    onDismiss: () -> Unit,
) {
    val state by AuthWebStudioEngine.state.collectAsStateWithLifecycle()
    val jettySnap by org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.snapshot.collectAsStateWithLifecycle()
    var activeTab by remember { mutableStateOf(WebStudioTab.OVERVIEW) }
    var ruleInput by remember { mutableStateOf("") }
    var mbeanQuery by remember { mutableStateOf("") }
    var terminalInput by remember { mutableStateOf("") }
    var threads by remember { mutableStateOf(AuthWebStudioEngine.snapshotThreads()) }
    var isUpdatingFilters by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .widthIn(max = 640.dp)
                .heightIn(max = 720.dp)
                .testTag("auth_web_studio_modal"),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF10141F),
            border = BorderStroke(1.dp, Color(0xFF28324A)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SpotUI Auth Web Studio",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                        )
                        Text(
                            text = "WebViewKit · DomReady · SecurityManager · SSLManager · AdBlock",
                            color = Color(0xFF9BA8C7),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("web_studio_close_button"),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Web Studio", tint = Color.White)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WebStudioTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = {
                                activeTab = tab
                                if (tab == WebStudioTab.THREADS) {
                                    threads = AuthWebStudioEngine.snapshotThreads()
                                }
                            },
                            label = { Text(tab.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF1DB954),
                                selectedLabelColor = Color.Black,
                                containerColor = Color(0xFF192030),
                                labelColor = Color(0xFFD5DDF0),
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (activeTab) {
                        WebStudioTab.OVERVIEW -> {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StudioStatCard("Requests", "${state.totalRequests}", Color(0xFF1DB954), Modifier.weight(1f))
                                    StudioStatCard("Blocked", "${state.blockedRequests}", Color(0xFFFF8A65), Modifier.weight(1f))
                                    StudioStatCard("SSL Certs", "${state.sslCerts.size}", Color(0xFF7FA6FF), Modifier.weight(1f))
                                    StudioStatCard("AdRules", "${AdvancedAdBlocker.domainRuleCount()}", Color(0xFFE1B12C), Modifier.weight(1f))
                                }
                            }
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF28324A)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text("Live Auth WebView Telemetry", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text(
                                                text = if (state.lastLoadMs > 0L) "DOM ${state.lastLoadMs} ms" else "Active (${state.activeTabCount} tab)",
                                                color = Color(0xFF56E38B),
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                        }
                                        RealTimeChart(
                                            points = state.throughputHistory,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp),
                                        )
                                    }
                                }
                            }
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF28324A)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text("Login WebView + Eclipse MrBean Jetty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(
                                            "Provider: ${WebViewKit.getWebViewPackageSummary()}",
                                            color = Color(0xFF56E38B),
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        Text(
                                            "Jetty MBeans: ${jettySnap.mbeanCount} · MIME: ${jettySnap.mimeRuleCount} · H2 Accel Hits: ${jettySnap.h2AcceleratedSubresources}",
                                            color = Color(0xFF93B4FF),
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        Text(
                                            "WebViewKit · LoginWebViewClient · JettyMrbeanRuntime · DomReady · SecureNativeBridge · AdvancedAdBlocker",
                                            color = Color(0xFFAEB9D4),
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }

                        WebStudioTab.MRBEAN -> {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF2D4363)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Eclipse MrBean / Jetty Bridge", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                                Text(
                                                    "Proto: ${jettySnap.activeProtocolsSummary} · H2 Streams: ${jettySnap.http2MaxConcurrentStreams}",
                                                    color = Color(0xFF9EB9FF),
                                                    fontSize = 11.sp,
                                                )
                                            }
                                            FilterChip(
                                                selected = jettySnap.webViewBridgeEnabled,
                                                onClick = {
                                                    val next = !jettySnap.webViewBridgeEnabled
                                                    org.eclipse.Mrbean.client.MrbeanNetworkSettings.setWebViewBridgeEnabled(context, next)
                                                    org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.ensureInitialized(context)
                                                },
                                                label = { Text(if (jettySnap.webViewBridgeEnabled) "H2 Bridge ON" else "Native Only", fontSize = 11.sp) },
                                                modifier = Modifier.heightIn(min = 48.dp),
                                            )
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            StudioStatCard("MBeans", "${jettySnap.mbeanCount}", Color(0xFF7FA6FF), Modifier.weight(1f))
                                            StudioStatCard("MIME", "${jettySnap.mimeRuleCount}", Color(0xFF1DB954), Modifier.weight(1f))
                                            StudioStatCard("H2 Hits", "${jettySnap.h2AcceleratedSubresources}", Color(0xFFE1B12C), Modifier.weight(1f))
                                            StudioStatCard("KB Saved", "${jettySnap.bytesAccelerated / 1024L}", Color(0xFF56E38B), Modifier.weight(1f))
                                        }
                                        OutlinedTextField(
                                            value = mbeanQuery,
                                            onValueChange = { mbeanQuery = it },
                                            label = { Text("Filter Jetty MBeans (/org/eclipse/jetty)") },
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White,
                                                focusedBorderColor = Color(0xFF1DB954),
                                                unfocusedBorderColor = Color(0xFF2D3852),
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                            items(org.eclipse.Mrbean.jetty.JettyMrbeanRuntime.findMBean(mbeanQuery)) { bean ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF253049)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(bean.component, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                            Text(bean.category, color = Color(0xFF56E38B), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Text(bean.summary, color = Color(0xFFA4B1CD), fontSize = 11.sp)
                                        Text(
                                            bean.attributes.take(4).joinToString(" · ") { "${it.name}[${it.accessMode}]" },
                                            color = Color(0xFF7FA6FF),
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        WebStudioTab.SECURITY -> {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF28324A)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF56E38B))
                                            Text("AdBlock & Auth Domain Guard", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                        Text(
                                            text = "Rules loaded: ${AdvancedAdBlocker.domainRuleCount()} domains · Auth SSO/Captcha origins protected",
                                            color = Color(0xFFA4B1CD),
                                            fontSize = 12.sp,
                                        )
                                        Button(
                                            onClick = {
                                                if (!isUpdatingFilters) {
                                                    isUpdatingFilters = true
                                                    FilterListUpdater.updateAllFiltersAsync(
                                                        context.applicationContext,
                                                        object : FilterListUpdater.UpdateCallback {
                                                            override fun onUpdateStarted(totalFiles: Int) {
                                                                AuthWebStudioEngine.appendConsole("[AdBlock] Updating $totalFiles filter lists...")
                                                            }
                                                            override fun onProgress(filename: String, progress: Int) {}
                                                            override fun onFileCompleted(status: FilterListUpdater.UpdateStatus) {
                                                                AuthWebStudioEngine.appendConsole("[AdBlock] ${status.filename}: success=${status.success}, rules=${status.ruleCount}")
                                                            }
                                                            override fun onAllCompleted(results: List<FilterListUpdater.UpdateStatus>) {
                                                                AdvancedAdBlocker.reloadFromStorage(context.applicationContext)
                                                                isUpdatingFilters = false
                                                                Toast.makeText(context, "AdBlock filter lists synced", Toast.LENGTH_SHORT).show()
                                                            }
                                                            override fun onError(filename: String, error: String) {
                                                                AuthWebStudioEngine.appendConsole("[AdBlock] $filename error: $error")
                                                            }
                                                        },
                                                    )
                                                }
                                            },
                                            enabled = !isUpdatingFilters,
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954), contentColor = Color.Black),
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text(if (isUpdatingFilters) "Syncing EasyList & EasyPrivacy..." else "Sync EasyList & EasyPrivacy Filters", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF28324A)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("SecurityManager Host Rules", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        OutlinedTextField(
                                            value = ruleInput,
                                            onValueChange = { ruleInput = it },
                                            label = { Text("Domain / Host") },
                                            placeholder = { Text("e.g. tracker.example.com") },
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White,
                                                focusedBorderColor = Color(0xFF1DB954),
                                                unfocusedBorderColor = Color(0xFF2D3852),
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    AuthWebStudioEngine.addWhitelistRule(ruleInput)
                                                    ruleInput = ""
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954), contentColor = Color.Black),
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            ) {
                                                Text("Whitelist", fontWeight = FontWeight.Bold)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    AuthWebStudioEngine.toggleBlocklistRule(ruleInput)
                                                    ruleInput = ""
                                                },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            ) {
                                                Text("Toggle Block", color = Color(0xFFFF8A65))
                                            }
                                        }
                                        if (state.blocklist.isNotEmpty()) {
                                            Text(
                                                "Blocked: ${state.blocklist.joinToString()}",
                                                color = Color(0xFFFF8A65),
                                                fontSize = 11.sp,
                                            )
                                        }
                                    }
                                }
                            }
                            items(state.sslCerts) { cert ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF28324A)),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(Icons.Default.Lock, contentDescription = "TLS certificate", tint = Color(0xFF56E38B))
                                        Column {
                                            Text(cert.host, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                            Text(
                                                "IssuedTo: ${cert.issuedTo} · CA: ${cert.issuedBy} · Exp: ${cert.validUntil}",
                                                color = Color(0xFFA4B1CD),
                                                fontSize = 11.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        WebStudioTab.THREADS -> {
                            item {
                                Button(
                                    onClick = { threads = AuthWebStudioEngine.snapshotThreads() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF23314B), contentColor = Color.White),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Default.Memory, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Refresh Live JVM Threads (${threads.size})")
                                }
                            }
                            items(threads) { thread ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF161C2B),
                                    border = BorderStroke(1.dp, Color(0xFF242D44)),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            "${thread.name} · ${thread.state} (P${thread.priority})",
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                        )
                                        Text(
                                            thread.topFrame,
                                            color = Color(0xFF93A1BF),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                        )
                                    }
                                }
                            }
                        }

                        WebStudioTab.TERMINAL -> {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = terminalInput,
                                        onValueChange = { terminalInput = it },
                                        placeholder = { Text("/help, /status, /adblock, /threads, /cookies") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(
                                            onSend = {
                                                AuthWebStudioEngine.runTerminalCommand(terminalInput, activeUrl, activeWebView)
                                                terminalInput = ""
                                            },
                                        ),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White,
                                            focusedBorderColor = Color(0xFF1DB954),
                                            unfocusedBorderColor = Color(0xFF2D3852),
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                    Button(
                                        onClick = {
                                            AuthWebStudioEngine.runTerminalCommand(terminalInput, activeUrl, activeWebView)
                                            terminalInput = ""
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954), contentColor = Color.Black),
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Default.Terminal, contentDescription = "Execute command")
                                    }
                                }
                            }
                            items(state.terminalLines) { line ->
                                Text(
                                    text = line,
                                    color = if (line.contains("Blocked") || line.contains("Error")) Color(0xFFFF8A65) else Color(0xFFCFD8EE),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF0B0E17), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioStatCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF161C2B),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Text(label, color = Color(0xFFA9B4CE), fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun RealTimeChart(
    points: List<Float>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val safePoints = if (points.size >= 2) points else listOf(10f, 16f, 12f)
        val maxVal = (safePoints.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val stepX = size.width / (safePoints.size - 1).coerceAtLeast(1)

        drawLine(
            color = Color(0xFF28324A),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 1.dp.toPx(),
        )

        val linePath = Path()
        val fillPath = Path()
        safePoints.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - ((v / maxVal).coerceIn(0.05f, 0.95f) * size.height)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == safePoints.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                listOf(Color(0xFF1DB954).copy(alpha = 0.32f), Color.Transparent),
            ),
        )
        drawPath(
            path = linePath,
            color = Color(0xFF56E38B),
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
