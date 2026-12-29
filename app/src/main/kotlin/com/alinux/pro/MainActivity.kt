package com.alinux.pro

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.alinux.pro.ui.ALinuxApp
import com.alinux.pro.ui.theme.ALinuxProTheme

class MainActivity : ComponentActivity() {
  private val viewModel: AppViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    enableEdgeToEdge()
    setContent {
      ALinuxProTheme(darkTheme = true, dynamicColor = false) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          ALinuxApp(
            state = viewModel.state,
            viewModel = viewModel,
            openHarness = ::openHarness,
            openAnlandDisplay = ::openAnlandDisplay
          )
        }
      }
    }
  }

  private fun openHarness() {
    startActivity(Intent(this, HarnessWebActivity::class.java))
  }

  private fun openAnlandDisplay() {
    startActivity(Intent(this, AnlandDisplayActivity::class.java))
  }
}
