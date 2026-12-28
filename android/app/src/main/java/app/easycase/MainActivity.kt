package app.easycase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import app.easycase.core.AppLog
import app.easycase.ui.AppViewModel
import app.easycase.ui.EasyCaseRoot

class MainActivity : ComponentActivity() {
    private var viewModelRef: AppViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLog.init(applicationContext)
        super.onCreate(savedInstanceState)
        AppLog.info("Lifecycle", "MainActivity onCreate")
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel(
                factory = ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )
            viewModelRef = vm
            EasyCaseRoot(vm)
        }
    }

    override fun onResume() {
        super.onResume()
        AppLog.info("Lifecycle", "MainActivity onResume")
    }

    override fun onPause() {
        AppLog.info("Lifecycle", "MainActivity onPause")
        super.onPause()
        viewModelRef?.flushSave()
    }

    override fun onStop() {
        AppLog.info("Lifecycle", "MainActivity onStop")
        super.onStop()
        viewModelRef?.flushSave()
    }
}
