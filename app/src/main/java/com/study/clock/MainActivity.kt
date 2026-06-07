package com.study.clock

import android.Manifest
import android.content.pm.ActivityInfo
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
import com.study.clock.data.SettingsRepository
import com.study.clock.ui.screens.SettingsScreen
import com.study.clock.ui.screens.SettingsViewModel
import com.study.clock.ui.screens.SettingsViewModelFactory
import com.study.clock.ui.screens.TimerScreen
import com.study.clock.ui.screens.HistoryScreen
import com.study.clock.ui.screens.MainScreen
import com.study.clock.ui.theme.HomeworkClockTheme
import com.study.clock.concentration.config.CameraSpecsDetector

class MainActivity : ComponentActivity() {
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        // 권한 허용 여부 처리
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 거치대 시나리오: 시스템 자동회전 설정과 무관하게 물리적 방향을 추종한다.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR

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
    val database = remember { com.study.clock.data.HomeworkDatabase.getDatabase(context) }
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
    
    val authManager = remember { com.study.clock.ui.auth.AuthManager(context) }
    val startDest = if (authManager.getCurrentUid() == null) "login" else "main"
    
    NavHost(navController = navController, startDestination = startDest) {
        composable("login") {
            com.study.clock.ui.auth.LoginScreen(
                authManager = authManager,
                onLoginSuccess = {
                    navController.navigate("main") {
                        popUpTo("login") { inclusive = true }
                    }
                }
            )
        }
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
