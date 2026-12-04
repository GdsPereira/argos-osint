package com.argos.netlite

import android.Manifest
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.argos.netlite.ui.components.ArgosEyeLogo
import com.argos.netlite.ui.components.ArgosStatusPill
import com.argos.netlite.ui.screens.HistoryScreen
import com.argos.netlite.ui.screens.IntelScreen
import com.argos.netlite.ui.screens.NetworkScreen
import com.argos.netlite.ui.screens.SettingsScreen
import com.argos.netlite.ui.screens.ToolsScreen
import com.argos.netlite.ui.theme.ArgosBrushes
import com.argos.netlite.ui.theme.ArgosColors
import com.argos.netlite.ui.theme.ArgosNetLiteTheme
import com.argos.netlite.ui.theme.MonoFont
import com.argos.netlite.viewmodel.ArgosViewModel
import com.argos.netlite.viewmodel.MainTab

class MainActivity : ComponentActivity() {
    private val argosViewModel: ArgosViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        handleIncomingShareIntent(intent)
        setContent {
            ArgosNetLiteTheme {
                ArgosApp(vm = argosViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (streamUri != null) {
            argosViewModel.handleSharedFileUri(streamUri)
            return
        }
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!sharedText.isNullOrBlank()) {
            argosViewModel.handleSharedTextForOmni(sharedText)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArgosApp(vm: ArgosViewModel = viewModel()) {
    val activeTab by vm.activeTab.collectAsState()
    val wifi by vm.wifiInfo.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.refreshNetworkInfo(fetchPublicIp = false)
        vm.scanWifiAnalyzer()
    }

    val requestWifiPermissions = {
        val perms = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    Scaffold(
        containerColor = ArgosColors.BgCanvas,
        topBar = {
            Column(
                modifier = Modifier.background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0E172A), ArgosColors.BgSurface)
                    )
                )
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = ArgosColors.TextPrimary
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ArgosEyeLogo(modifier = Modifier.size(34.dp))
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "ARGOS",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp,
                                        letterSpacing = 1.4.sp
                                    )
                                    Surface(
                                        color = ArgosColors.AccentCyan.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, ArgosColors.AccentCyan.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = "v2.1",
                                            color = ArgosColors.AccentCyan,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = MonoFont,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "Tactical Recon & Threat Intel",
                                    color = ArgosColors.TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    },
                    actions = {
                        val statusColor = if (wifi.isWifi) ArgosColors.AccentEmerald
                        else if (wifi.isConnected) ArgosColors.AccentAmber
                        else ArgosColors.AccentRose
                        val statusLabel = if (wifi.isWifi) "WI-FI" else if (wifi.isConnected) "ONLINE" else "OFFLINE"
                        ArgosStatusPill(
                            text = statusLabel,
                            color = statusColor,
                            modifier = Modifier.padding(end = 14.dp)
                        )
                    }
                )
                HorizontalDivider(color = ArgosColors.BorderSubtle)
            }
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, ArgosColors.BgCanvas.copy(alpha = 0.96f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Surface(
                    color = Color(0xFF0D1628),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, Color(0xFF243452)),
                    shadowElevation = 12.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val icon: ImageVector = when (tab) {
                                MainTab.NETWORK -> Icons.Rounded.Radar
                                MainTab.INTEL -> Icons.Rounded.Psychology
                                MainTab.TOOLS -> Icons.Rounded.Build
                                MainTab.HISTORY -> Icons.Rounded.History
                                MainTab.SETTINGS -> Icons.Rounded.Settings
                            }
                            val itemShape = RoundedCornerShape(16.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(itemShape)
                                    .then(
                                        if (selected) Modifier.background(ArgosBrushes.BrandAccent)
                                        else Modifier.background(Color.Transparent)
                                    )
                                    .clickable { vm.selectTab(tab) }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tab.label,
                                    tint = if (selected) Color.White else ArgosColors.TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = tab.label,
                                    color = if (selected) Color.White else ArgosColors.TextMuted,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0A1222), ArgosColors.BgCanvas, Color(0xFF04070E))
                    )
                )
                .padding(innerPadding)
        ) {
            when (activeTab) {
                MainTab.NETWORK -> NetworkScreen(
                    viewModel = vm,
                    onRequestWifiPermissions = requestWifiPermissions
                )
                MainTab.INTEL -> IntelScreen(viewModel = vm)
                MainTab.TOOLS -> ToolsScreen(viewModel = vm)
                MainTab.HISTORY -> HistoryScreen(viewModel = vm)
                MainTab.SETTINGS -> SettingsScreen(
                    viewModel = vm,
                    onRequestWifiPermissions = requestWifiPermissions
                )
            }
        }
    }
}
