package com.homework.clock

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homework.clock.data.SettingsRepository
import com.homework.clock.ui.screens.SettingsScreen
import com.homework.clock.ui.screens.SettingsViewModel
import com.homework.clock.ui.screens.SettingsViewModelFactory
import com.homework.clock.ui.screens.TimerScreen
import com.homework.clock.ui.screens.HistoryScreen
import com.homework.clock.ui.screens.MainScreen
import com.homework.clock.ui.theme.HomeworkClockTheme
import com.homework.clock.concentration.config.CameraSpecsDetector

class MainActivity : ComponentActivity() {
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        // 권한 허용 여부 처리
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 알림 권한 요청 (Android 13 이상)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val repository = SettingsRepository(applicationContext)
        setContent {
            HomeworkClockTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    HomeworkClockApp(repository)
                }
            }
        }
    }
}

@Composable
fun HomeworkClockApp(repository: SettingsRepository) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val database = remember { com.homework.clock.data.HomeworkDatabase.getDatabase(context) }
    val dao = remember { database.concentrationDao() }
    
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModelFactory(
            repository = repository,
            concentrationDao = dao,
            analysisConfig = remember {
                val specs = CameraSpecsDetector.detect(context)
                CameraSpecsDetector.buildConfig(specs)
            }
        )
    )
    
    NavHost(navController = navController, startDestination = "main") {
        composable("main") {
            MainScreen(
                viewModel = viewModel,
                onStartTimer = { tasks ->
                    navController.navigate("timer")
                }
            )
        }
        composable("timer") {
            TimerScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
