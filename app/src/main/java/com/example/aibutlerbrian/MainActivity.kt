package com.example.aibutlerbrian

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.lepro.LeproPrefs
import com.example.aibutlerbrian.tuya.TuyaPrefs
import com.example.aibutlerbrian.ui.DashboardScreen
import com.example.aibutlerbrian.ui.theme.AIButlerBrianTheme
import com.example.aibutlerbrian.v2.V2DeckTrackpadScreen
import com.example.aibutlerbrian.voice.BrianWakeWordService

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.RECORD_AUDIO] == true) {
            startWakeWordService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TuyaPrefs.seedDefaultsIfEmpty(this)
        LeproPrefs.seedDefaultsIfEmpty(this)
        GoogleHomeController.registerPermissionCaller(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        setContent {
            AIButlerBrianTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background
                ) { innerPadding ->
                    if (BuildConfig.IS_V2_EDITION) {
                        V2DeckTrackpadScreen(
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        DashboardScreen(
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
        requestPermissionsAndStartWakeWord()
    }

    private fun requestPermissionsAndStartWakeWord() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startWakeWordService()
            return
        }

        val permissions = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun startWakeWordService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, BrianWakeWordService::class.java)
        )
    }
}
