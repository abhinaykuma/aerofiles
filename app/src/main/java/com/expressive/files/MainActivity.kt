package com.expressive.files

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import com.expressive.files.data.UpdateChecker
import com.expressive.files.ui.FyloExpressiveApp

class MainActivity : FragmentActivity() {
    private val openUpdateSignal = mutableStateOf(false)
    private val externalOpenUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            FyloExpressiveApp(
                openUpdateFromNotification = openUpdateSignal.value,
                onConsumedUpdateNotification = { openUpdateSignal.value = false },
                externalOpenUri = externalOpenUri.value,
                onConsumedExternalUri = { externalOpenUri.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(UpdateChecker.EXTRA_OPEN_APP_UPDATE, false)) {
            openUpdateSignal.value = true
        }
        val action = intent.action
        val dataUri = intent.data
        if ((action == Intent.ACTION_VIEW || action == Intent.ACTION_EDIT) && dataUri != null) {
            externalOpenUri.value = dataUri
        }
    }
}
