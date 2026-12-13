package com.ugryum.bridge

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class UgryumListener : NotificationListenerService() {
    private var lastTrack = ""
    private var lastSendMs = 0L
    private val seenNotes = LinkedHashSet<String>()
    private val attachedTokens = HashSet<String>()

    private val mediaPackages = setOf(
        "ru.yandex.music",
        "com.spotify.music",
        "com.google.android.apps.youtube.music",
        "com.apple.android.music",
        "com.soundcloud.android",
        "com.vkontakte.android.music",
        "deezer.android.app",
        "com.aimp.player",
        "com.maxmpz.audioplayer"
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        BleManager.connect(this)
        setupMediaTracker()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName || sbn.isOngoing || pkg in mediaPackages) return

        val n = sbn.notification
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = n.extras
        val template = extras.getString(Notification.EXTRA_TEMPLATE) ?: ""

        if (n.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            template.contains("MediaStyle", ignoreCase = true)
        ) return

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isInteractive && n.category != Notification.CATEGORY_CALL) return

        BleManager.connect(this)
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.replace("|", " ") ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.replace("|", " ") ?: ""
        val appName = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString().replace("|", " ")
        } catch (e: Exception) { pkg }

        if (n.category == Notification.CATEGORY_CALL) {
            BleManager.sendLine("call ${title.ifEmpty { "Call" }}|incoming")
        } else if (title.isNotEmpty() || text.isNotEmpty()) {
            val uid = "${sbn.key}|${n.`when`}|$title|$text"
            if (!seenNotes.add(uid)) return
            if (seenNotes.size > 150) {
                seenNotes.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
            }
            val now = System.currentTimeMillis()
            if (now - lastSendMs < 10000L) return
            lastSendMs = now
            BleManager.sendLine("note $appName|$title|$text")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.notification.category == Notification.CATEGORY_CALL) BleManager.sendLine("call ")
    }

    private fun setupMediaTracker() {
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, UgryumListener::class.java)
            val cb = MediaSessionManager.OnActiveSessionsChangedListener { list ->
                val active = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
                if (active != null) {
                    attach(active)
                    push(active)
                }
            }
            msm.addOnActiveSessionsChangedListener(cb, comp)
            val initial = msm.getActiveSessions(comp)
            val active = initial.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: initial.firstOrNull()
            if (active != null) {
                attach(active)
                push(active)
            }
        } catch (_: Exception) {}
    }

    private fun attach(ctrl: MediaController) {
        val tok = ctrl.sessionToken.toString()
        if (!attachedTokens.add(tok)) return
        ctrl.registerCallback(object : MediaController.Callback() {
            override fun onMetadataChanged(m: MediaMetadata?) { push(ctrl) }
            override fun onPlaybackStateChanged(s: PlaybackState?) { push(ctrl) }
        })
    }

    private fun push(ctrl: MediaController) {
        val meta = ctrl.metadata ?: return
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)?.replace("|", " ") ?: return
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)?.replace("|", " ") ?: ""
        val dur = (meta.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000L).toInt().coerceAtLeast(1)
        val pos = ((ctrl.playbackState?.position ?: 0L) / 1000f)
        val playing = if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) 1 else 0
        val sig = "$title|$artist|$playing"
        if (sig == lastTrack) return
        lastTrack = sig
        BleManager.sendLine("track $title|$artist|$dur|$pos|$playing")
    }
}
