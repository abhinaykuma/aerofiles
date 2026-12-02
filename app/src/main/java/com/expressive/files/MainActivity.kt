package com.expressive.files

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import com.expressive.files.data.UpdateChecker
import com.expressive.files.ui.FyloExpressiveApp

class MainActivity : FragmentActivity() {
    private val openUpdateSignal = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(UpdateChecker.EXTRA_OPEN_APP_UPDATE, false) == true) {
            openUpdateSignal.value = true
        }
        setContent {
            FyloExpressiveApp(
                openUpdateFromNotification = openUpdateSignal.value,
                onConsumedUpdateNotification = { openUpdateSignal.value = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(UpdateChecker.EXTRA_OPEN_APP_UPDATE, false)) {
            openUpdateSignal.value = true
        }
    }
}
