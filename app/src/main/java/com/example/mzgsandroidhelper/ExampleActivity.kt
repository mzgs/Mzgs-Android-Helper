package com.example.mzgsandroidhelper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mzgsandroidhelper.ui.theme.MzgsAndroidHelperTheme
import com.mzgs.helper.Ads

class ExampleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Always finish() inside onAdClosed — never immediately after showInterstitialWithCycle().
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                isEnabled = false
                Ads.showInterstitialWithCycle(
                    activity = this@ExampleActivity,
                    name = "interstitial_example_back",
                    defaultValue = 2,
                ) {
                    if (!isFinishing && !isDestroyed) {
                        finish()
                    }
                }
            }
        })

        setContent {
            MzgsAndroidHelperTheme {
                ExampleScreen(onClose = { onBackPressedDispatcher.onBackPressed() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExampleScreen(onClose: () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Example Activity") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "This is an example activity screen.",
                style = MaterialTheme.typography.bodyLarge
            )
            Button(onClick = onClose) {
                Text("Back")
            }
        }
    }
}
