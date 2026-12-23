package fr.monposte

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private lateinit var nav: Nav

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nav = Nav(engine)
        if (BuildConfig.DEBUG) intent.getStringExtra("fake")?.let { engine.spotify.apiBase = "$it/v1"; engine.spotify.accountsBase = it }
        if (savedInstanceState == null) handle(intent)
        setContent { Root(nav, this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        val uri = i.data
        when {
            i.action == Intent.ACTION_VIEW && uri?.scheme == "monposte" -> nav.finishLogin(uri)
            i.action == Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { nav.shared(it) }
        }
    }

    override fun onStart() { super.onStart(); engine.uiVisible = true; engine.loadEpisodes() }

    override fun onStop() {
        super.onStop()
        engine.uiVisible = false
        if (!isChangingConfigurations) nav.lock()
    }
}
