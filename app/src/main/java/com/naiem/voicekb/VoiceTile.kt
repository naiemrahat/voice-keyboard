package com.naiem.voicekb

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

// উপর থেকে টেনে নামানো Quick Settings-এ "🎤 Voice Type" টাইল: চাপলে শোনা শুরু, আবার চাপলে লিখে দেয়।
class VoiceTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let {
            it.state = if (MicService.current != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            it.label = if (MicService.current != null) "থামাও" else "Voice Type"
            it.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val pi = PendingIntent.getActivity(this, 2,
            Intent(this, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        try { startActivityAndCollapse(pi) } catch (_: Throwable) {}
    }
}
