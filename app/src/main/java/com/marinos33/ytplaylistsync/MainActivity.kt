package com.marinos33.ytplaylistsync

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.snackbar.Snackbar
import com.marinos33.ytplaylistsync.common.collectIn
import com.marinos33.ytplaylistsync.common.findWebUrl
import com.marinos33.ytplaylistsync.common.hasStoragePermission
import com.marinos33.ytplaylistsync.common.isOnMobileData
import com.marinos33.ytplaylistsync.common.isPlaylistUrl
import com.marinos33.ytplaylistsync.databinding.ActivityMainBinding
import com.marinos33.ytplaylistsync.services.preferences.PrefsManager
import com.marinos33.ytplaylistsync.services.youtubedl.DownloadEvent
import com.marinos33.ytplaylistsync.services.youtubedl.YoutubeDLService
import com.marinos33.ytplaylistsync.ui.downloader.DownloaderViewModel
import com.marinos33.ytplaylistsync.ui.playlist.PlaylistsViewModel
import com.marinos33.ytplaylistsync.ui.settings.SettingsActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val playlists: PlaylistsViewModel by viewModels()
    private val downloader: DownloaderViewModel by viewModels()

    @Inject
    lateinit var youtubeDL: YoutubeDLService

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        // downloads work without the notification
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()

        val host = supportFragmentManager.findFragmentById(R.id.nav_host_fragment_activity_main) as NavHostFragment
        binding.navView.setupWithNavController(host.navController)

        youtubeDL.prepare()
        // collected here because a download can end while any screen is displayed
        youtubeDL.events.collectIn(this) { event ->
            showMessage(
                when (event) {
                    is DownloadEvent.FileSaved -> getString(R.string.file_saved)
                    is DownloadEvent.FileFailed -> getString(R.string.file_failed, event.reason)
                    is DownloadEvent.InitializationFailed -> getString(R.string.initialization_failed, event.reason)
                }
            )
        }

        // the intent stays the same after a rotation
        if (savedInstanceState == null) openSharedLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openSharedLink(intent)
    }

    private fun openSharedLink(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val url = findWebUrl(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()) ?: return
        if (isPlaylistUrl(url)) {
            playlists.sharedLink.value = url
            binding.navView.selectedItemId = R.id.navigation_playlists
        } else {
            downloader.sharedLink.value = url
            binding.navView.selectedItemId = R.id.navigation_downloader
        }
    }

    /** The navigation bar or rail handles its own insets. */
    private fun applyInsets() {
        val isRail = (binding.navView as View) is NavigationRailView
        ViewCompat.setOnApplyWindowInsetsListener(binding.content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (!isRail) binding.navView.isVisible = keyboard == 0
            view.updatePadding(
                left = if (isRail) 0 else bars.left,
                top = bars.top,
                right = bars.right,
                bottom = maxOf(keyboard, if (isRail) bars.bottom else 0)
            )
            WindowInsetsCompat.CONSUMED
        }
    }

    fun showMessage(text: String, @StringRes action: Int? = null, onAction: () -> Unit = {}) {
        val message = Snackbar.make(binding.content, text, Snackbar.LENGTH_LONG)
        message.setTextMaxLines(5)
        if (action != null) message.setAction(action) { onAction() }
        findViewById<View>(R.id.add_button)?.takeIf { it.isShown }?.let { message.anchorView = it }
        message.show()
    }

    /** Run [download], or tell the user what prevents it and how to change that. */
    fun whenDownloadAllowed(download: () -> Unit) {
        when {
            !hasStoragePermission() ->
                showMessage(getString(R.string.storage_needed), R.string.allow, ::openStoragePermission)
            PrefsManager.getBoolean("wifi_only", false) && isOnMobileData(this) ->
                showMessage(getString(R.string.wifi_needed), R.string.settings) {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            else -> {
                askForNotifications()
                download()
            }
        }
    }

    private fun openStoragePermission() {
        try {
            val uri = Uri.fromParts("package", packageName, null)
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    /** Android stops showing the question by itself once it was refused. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
