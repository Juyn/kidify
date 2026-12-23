package fr.monposte

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Remplace le navigateur dans un émulateur qui n'en a pas : suit la redirection du faux Spotify. */
class FauxNavigateur : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = URL(intent.dataString)
        thread {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            val to = c.getHeaderField("Location")
            Thread.sleep(3000)
            runOnUiThread { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(to))); finish() }
        }
    }
}
