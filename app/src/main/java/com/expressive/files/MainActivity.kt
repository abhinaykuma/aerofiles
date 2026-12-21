package com.expressive.files

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import com.expressive.files.data.UpdateChecker
import com.expressive.files.ui.FyloExpressiveApp

class MainActivity : FragmentActivity() {
    private val openUpdateSignal = mutableStateOf(false)
    private val externalOpenUri = mutableStateOf<Uri?>(null)
    private val externalOpenToken = androidx.compose.runtime.mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIncomingIntent(intent)
        setContent {
            FyloExpressiveApp(
                openUpdateFromNotification = openUpdateSignal.value,
                onConsumedUpdateNotification = { openUpdateSignal.value = false },
                externalOpenUri = externalOpenUri.value,
                externalOpenToken = externalOpenToken.longValue,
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
        val sendUri = if (action == Intent.ACTION_SEND) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            null
        }
        val targetUri = when (action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> dataUri
            Intent.ACTION_SEND -> sendUri ?: dataUri
            else -> null
        }
        if (targetUri != null) {
            externalOpenUri.value = targetUri
            externalOpenToken.longValue = System.nanoTime()
        }
    }
}
