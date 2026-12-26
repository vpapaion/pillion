package app.pillion.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import app.pillion.core.tr

/**
 * Invisible step behind the "Black screen" notification button. An activity, unlike a service
 * intent, also closes the notification shade; then it finishes, returning to the shared app.
 */
class PocketActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PocketScreen.allowed(this)) {
            runCatching { startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_POCKET)) }
        } else {
            Toast.makeText(this, tr(
                "Allow Pillion to display over other apps, then try again.",
                "Επίτρεψε στο Pillion την εμφάνιση πάνω από άλλες εφαρμογές και δοκίμασε ξανά.",
            ), Toast.LENGTH_LONG).show()
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        finish()
    }
}
