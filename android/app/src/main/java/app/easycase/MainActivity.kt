package app.easycase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import app.easycase.ui.AppViewModel
import app.easycase.ui.EasyCaseRoot

class MainActivity : ComponentActivity() {
    private var viewModelRef: AppViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel(
                factory = ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )
            viewModelRef = vm
            EasyCaseRoot(vm)
        }
    }

    override fun onPause() {
        super.onPause()
        viewModelRef?.flushSave()
    }

    override fun onStop() {
        super.onStop()
        viewModelRef?.flushSave()
    }
}
