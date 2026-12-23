package com.meloa.music.presentation.provider

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meloa.music.data.preferences.InterfaceAppearance
import com.meloa.music.data.preferences.ThemePreferencesRepository
import com.meloa.music.presentation.viewmodel.MornyeVerificationViewModel
import com.meloa.music.ui.theme.MeloaMusicTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Embedded account verification. No extension URL, callback, token or script is shown to users. */
@AndroidEntryPoint
class MornyeVerificationActivity : ComponentActivity() {
    @Inject lateinit var themePreferencesRepository: ThemePreferencesRepository

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.meloa.music.utils.AppLocaleManager.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val providerId = intent.getStringExtra(EXTRA_PROVIDER_ID).orEmpty()
        val providerName = intent.getStringExtra(EXTRA_PROVIDER_NAME).orEmpty().ifBlank { "music service" }
        if (providerId.isBlank()) {
            finish()
            return
        }
        setContent {
            val appearance by themePreferencesRepository.interfaceAppearanceFlow
                .collectAsStateWithLifecycle(initialValue = InterfaceAppearance())
            MeloaMusicTheme(interfaceAppearance = appearance) {
                MornyeVerificationScreen(
                    providerId = providerId,
                    providerName = providerName,
                    onClose = { finish() },
                    onVerified = {
                        setResult(RESULT_OK)
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_PROVIDER_ID = "provider_id"
        const val EXTRA_PROVIDER_NAME = "provider_name"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MornyeVerificationScreen(
    providerId: String,
    providerName: String,
    onClose: () -> Unit,
    onVerified: () -> Unit,
    viewModel: MornyeVerificationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var showPaste by remember { mutableStateOf(false) }
    var pastedLink by remember { mutableStateOf("") }

    LaunchedEffect(providerId) { viewModel.start(providerId) }
    LaunchedEffect(state.complete) { if (state.complete) onVerified() }
    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to $providerName") },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    state.pending?.let { pending ->
                        IconButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pending.authUrl)))
                            }
                        }) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = "Open in browser")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.loading -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text("Connecting to $providerName…")
                }
                state.pending != null -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            createVerificationWebView(viewContext, viewModel::onCallback).also {
                                webView = it
                            }
                        },
                        update = { view ->
                            val url = state.pending?.authUrl.orEmpty()
                            // Load each challenge once; state changes or page redirects must not reset it.
                            if (url.isNotBlank() && view.tag != url && !state.completing) {
                                view.tag = url
                                view.loadUrl(url)
                            }
                        },
                    )
                    if (state.completing) CircularProgressIndicator()
                }
                else -> {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(state.error ?: "Sign-in couldn't be opened for $providerName.")
                        Button(onClick = { viewModel.start(providerId) }) { Text("Try again") }
                    }
                }
            }

            state.error?.takeIf { state.pending != null && !state.completing }?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
            webView = null
        }
    }

    if (!state.complete) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            OutlinedButton(
                onClick = { showPaste = true },
                modifier = Modifier.padding(bottom = 72.dp),
            ) {
                Text("Use a confirmation link")
            }
        }
    }

    if (showPaste) {
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("Finish in Meloa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("If you signed in in your browser, paste the confirmation link here.")
                    OutlinedTextField(
                        value = pastedLink,
                        onValueChange = { pastedLink = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Confirmation link") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.onCallback(pastedLink)
                    pastedLink = ""
                    showPaste = false
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showPaste = false }) { Text("Cancel") }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createVerificationWebView(
    context: Context,
    onCallback: (String) -> Unit,
): WebView = WebView(context).apply {
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        safeBrowsingEnabled = true
        userAgentString = "$userAgentString Meloa/1.0 Mobile"
    }
    val owner = this
    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(owner, true)
    }
    webViewClient = object : WebViewClient() {
        private fun handleCallback(url: String): Boolean {
            if (com.meloa.music.data.provider.MornyeAuthCallbackParser.parse(url) == null) return false
            onCallback(url)
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (handleCallback(url)) return true
            return !request.url.scheme.equals("https", ignoreCase = true)
        }

        @Suppress("DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            if (handleCallback(url)) return true
            return !url.startsWith("https://", ignoreCase = true)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (view != null && url != null && handleCallback(url)) {
                view.stopLoading()
            }
        }
    }
}
